package dev.defekt.test

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.DefektFileContext
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.valueOrDefault
import dev.defekt.test.utils.DefektTestCompiler
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.KtLightSourceElement
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.fir.FirAnnotationContainer
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.checkers.unwrapVarargValue
import org.jetbrains.kotlin.fir.analysis.collectors.AbstractDiagnosticCollector
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.findArgumentByName
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.io.path.Path

private const val FORBIDDEN_SUPPRESS_RULE_NAME = "ForbiddenSuppress"
private val suppressWarningsClassId = ClassId(FqName("java.lang"), Name.identifier("SuppressWarnings"))
private val valueArgName = Name.identifier("value")

/**
 * Compiles [content] (and optional [dependencies] and [javaSources]) with full K2 FIR type resolution,
 * executes this [Rule] on the target [fileName], and returns all unsuppressed [Finding]s.
 */
fun Rule.lint(
    @Language("kotlin") content: String,
    @Language("kotlin") vararg dependencies: String,
    fileName: String = "Test.kt",
    languageVersionSettings: LanguageVersionSettings = FakeLanguageVersionSettings(),
    javaSources: Map<String, String> = emptyMap(),
): List<Finding> {
    val collected = mutableListOf<Finding>()
    val registrar = SingleRuleFirExtensionRegistrar(
        rule = this,
        targetFileName = fileName,
        content = content,
        onFindings = { collected.addAll(it) },
    )
    val _ = DefektTestCompiler.compileFir(
        content = content,
        dependencies = dependencies.toList(),
        fileName = fileName,
        languageVersionSettings = languageVersionSettings,
        javaSources = javaSources,
        extensionRegistrars = listOf(registrar),
    )
    return collected.toList()
}

private class SingleRuleFirExtensionRegistrar(
    private val rule: Rule,
    private val targetFileName: String,
    private val content: String,
    private val onFindings: (List<Finding>) -> Unit,
) : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        +FirAdditionalCheckersExtension.Factory { session ->
            SingleRuleAdditionalCheckersExtension(session, rule, targetFileName, content, onFindings)
        }
    }
}

private class SingleRuleAdditionalCheckersExtension(
    session: FirSession,
    private val rule: Rule,
    private val targetFileName: String,
    private val content: String,
    private val onFindings: (List<Finding>) -> Unit,
) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers: DeclarationCheckers = object : DeclarationCheckers() {
        override val fileCheckers: Set<FirDeclarationChecker<FirFile>> = setOf(
            SingleRuleFileChecker(rule, targetFileName, content, onFindings),
        )
    }
}

private class SingleRuleFileChecker(
    private val rule: Rule,
    private val targetFileName: String,
    private val content: String,
    private val onFindings: (List<Finding>) -> Unit,
) : FirDeclarationChecker<FirFile>(rule.mppCheckerKind) {

    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirFile) {
        val sourceFile = declaration.sourceFile ?: return
        if (sourceFile.name != targetFileName) return
        val linesMapping = declaration.sourceFileLinesMapping ?: return

        val lightTree = (declaration.source as? KtLightSourceElement)?.let { lightSource ->
            LightTreeContext(
                treeStructure = lightSource.treeStructure,
                root = lightSource.treeStructure.root,
                sourceText = content,
                linesMapping = linesMapping,
            )
        }

        val fileContext = DefektFileContext(
            file = declaration,
            session = context.session,
            checkerContext = context,
            languageVersionSettings = context.languageVersionSettings,
            sourceFile = sourceFile,
            linesMapping = linesMapping,
            path = Path(sourceFile.path ?: sourceFile.name),
            text = content,
            lightTree = lightTree,
        )

        val rawFindings = rule.visitFile(fileContext)
        if (rawFindings.isEmpty()) return

        if (rule.ruleName.value.equals(FORBIDDEN_SUPPRESS_RULE_NAME, ignoreCase = true)) {
            onFindings(rawFindings)
            return
        }

        val suppressionIndex = collectTestSuppressions(declaration, context)
        val suppressionKeys = buildRuleSuppressionKeys(rule)
        val unsuppressed = rawFindings.filterNot { finding ->
            suppressionIndex.isSuppressed(finding, suppressionKeys)
        }
        onFindings(unsuppressed)
    }
}

private class TestSuppressionIndex(
    private val fileLevel: Set<String>,
    private val byElement: IdentityHashMap<FirElement, Set<String>>,
    private val byRange: List<Pair<IntRange, Set<String>>>,
    private val allWarningsSuppressed: Boolean,
) {
    fun isSuppressed(finding: Finding, keys: Set<String>): Boolean {
        if (allWarningsSuppressed) return true
        val active = linkedSetOf<String>()
        active.addAll(fileLevel)
        finding.entity.element?.let { element ->
            byElement[element]?.let(active::addAll)
        }
        val textRange = finding.entity.location.text
        for ((range, names) in byRange) {
            if (textRange.start >= range.first && textRange.end <= range.last) {
                active.addAll(names)
            }
        }
        return active.any { it in keys }
    }
}

private fun collectTestSuppressions(file: FirFile, context: CheckerContext): TestSuppressionIndex {
    val fileLevel = linkedSetOf<String>()
    context.suppressedDiagnostics.forEach { fileLevel.add(it.uppercase(Locale.ROOT)) }
    extractSuppressedNames(file).forEach { fileLevel.add(it) }

    val byElement = IdentityHashMap<FirElement, Set<String>>()
    val byRange = mutableListOf<Pair<IntRange, Set<String>>>()
    val stack = ArrayDeque<Set<String>>()
    stack.addLast(fileLevel.toSet())

    file.accept(
        object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                val added = if (element is FirAnnotationContainer && element !== file) {
                    extractSuppressedNames(element)
                } else {
                    emptySet()
                }
                val current = if (added.isEmpty()) {
                    stack.last()
                } else {
                    (stack.last() + added).also {
                        val source = element.source
                        if (source != null && source.kind is KtRealSourceElementKind) {
                            byRange.add((source.startOffset..source.endOffset) to added)
                        }
                    }
                }
                byElement[element] = current
                stack.addLast(current)
                element.acceptChildren(this)
                val _ = stack.removeLast()
            }
        }
    )

    return TestSuppressionIndex(
        fileLevel = fileLevel,
        byElement = byElement,
        byRange = byRange,
        allWarningsSuppressed = context.allWarningsSuppressed || "WARNINGS" in fileLevel,
    )
}

private fun extractSuppressedNames(container: FirAnnotationContainer): Set<String> {
    val names = linkedSetOf<String>()
    AbstractDiagnosticCollector.getDiagnosticsSuppressedForContainer(container)?.forEach { name ->
        names.add(name.uppercase(Locale.ROOT))
    }
    val annotations = if (container is FirDeclaration) {
        container.symbol.resolvedAnnotationsWithArguments
    } else {
        container.annotations
    }
    for (annotation in annotations) {
        val classType = annotation.annotationTypeRef.coneType as? ConeClassLikeType ?: continue
        if (classType.lookupTag.classId != suppressWarningsClassId) continue
        val valueArg = annotation.findArgumentByName(valueArgName) ?: continue
        for (expr in valueArg.unwrapVarargValue()) {
            val literal = expr as? FirLiteralExpression ?: continue
            val stringValue = literal.value as? String ?: continue
            names.add(stringValue.uppercase(Locale.ROOT))
        }
    }
    return names
}

private fun buildRuleSuppressionKeys(rule: Rule): Set<String> {
    val keys = linkedSetOf("ALL", "WARNINGS")
    val names = buildList {
        add(rule.ruleName.value)
        rule.javaClass.getAnnotation(Alias::class.java)?.values?.forEach(::add)
        rule.config.valueOrDefault(Config.ALIASES_KEY, emptyList<String>()).forEach(::add)
    }
    for (name in names) {
        val upper = name.uppercase(Locale.ROOT)
        keys.add(upper)
        keys.add("DEFEKT.$upper")
        keys.add("DEFEKT:$upper")
        keys.add("DETEKT.$upper")
        keys.add("DETEKT:$upper")
    }
    return keys
}
