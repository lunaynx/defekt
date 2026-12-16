package dev.defekt.compiler

import dev.defekt.api.Baseline
import dev.defekt.api.DefektFileContext
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.Suppressor
import dev.defekt.core.RuleDescriptor
import dev.defekt.core.baseline.BaselineId
import dev.defekt.core.findings.FindingsStorage
import dev.defekt.core.findings.RecordedFinding
import dev.defekt.core.shouldAnalyzePath
import org.jetbrains.kotlin.KtInMemoryTextSourceFile
import org.jetbrains.kotlin.KtLightSourceElement
import org.jetbrains.kotlin.KtSourceFile
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.FirFile
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.Path
import kotlin.io.path.name
import kotlin.io.path.relativeToOrNull

/**
 * Shared runtime state for a defekt compiler plugin invocation.
 */
class DefektRuntime(
    val activeRules: List<RuleDescriptor>,
    val diagnostics: DefektDiagnostics,
    val baseline: Baseline?,
    val findingsDir: Path?,
    val basePath: Path,
    val suppressorProvider: (Rule) -> List<Suppressor> = { emptyList() },
) {
    private val perFileFindings = ConcurrentHashMap<String, MutableMap<MppCheckerKind, List<RecordedFinding>>>()

    internal val rulesByMppKind: Map<MppCheckerKind, List<PreparedRule>> =
        activeRules.map { descriptor ->
            val rule = descriptor.ruleProvider(descriptor.config)
            PreparedRule(
                descriptor = descriptor,
                rule = rule,
                suppressors = suppressorProvider(rule),
            )
        }.groupBy { it.rule.mppCheckerKind }

    internal fun recordPassFindings(
        filePathKey: String,
        mppKind: MppCheckerKind,
        passFindings: List<RecordedFinding>,
    ) {
        val dir = findingsDir ?: return
        val byKind = perFileFindings.computeIfAbsent(filePathKey) { ConcurrentHashMap() }
        byKind[mppKind] = passFindings
        val combined = byKind.values.flatten()
        FindingsStorage.writeForFile(dir, filePathKey, combined)
    }
}

internal data class PreparedRule(
    val descriptor: RuleDescriptor,
    val rule: Rule,
    val suppressors: List<Suppressor>,
)

/**
 * Registers defekt's common and platform [FirFile] checkers into Kotlin's FIR checker pipeline.
 */
class DefektAdditionalCheckersExtension(
    session: FirSession,
    private val runtime: DefektRuntime,
) : FirAdditionalCheckersExtension(session) {

    override val declarationCheckers: DeclarationCheckers = object : DeclarationCheckers() {
        override val fileCheckers: Set<FirDeclarationChecker<FirFile>> = setOf(
            DefektFileChecker(MppCheckerKind.Common, runtime),
            DefektFileChecker(MppCheckerKind.Platform, runtime),
        )
    }
}

/**
 * Thin [FirDeclarationChecker] dispatching active defekt rules matching [mppKind] on each compiled [FirFile].
 */
class DefektFileChecker(
    mppKind: MppCheckerKind,
    private val runtime: DefektRuntime,
) : FirDeclarationChecker<FirFile>(mppKind) {

    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirFile) {
        val sourceFile = declaration.sourceFile ?: return
        val linesMapping = declaration.sourceFileLinesMapping ?: return
        val filePath = Path(sourceFile.path ?: sourceFile.name)
        val filePathKey = relativePathString(filePath, runtime.basePath)

        val rulesForKind = runtime.rulesByMppKind[mppKind].orEmpty()
        if (rulesForKind.isEmpty()) {
            runtime.recordPassFindings(filePathKey, mppKind, emptyList())
            return
        }

        val applicableRules = rulesForKind.filter { prepared ->
            prepared.descriptor.config.shouldAnalyzePath(filePath, runtime.basePath)
        }
        if (applicableRules.isEmpty()) {
            runtime.recordPassFindings(filePathKey, mppKind, emptyList())
            return
        }

        val text = readSourceText(declaration, sourceFile)
        val lightTree = (declaration.source as? KtLightSourceElement)?.let { lightSource ->
            LightTreeContext(
                treeStructure = lightSource.treeStructure,
                root = lightSource.treeStructure.root,
                sourceText = text,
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
            path = filePath,
            text = text,
            lightTree = lightTree,
        )

        val suppressionIndex = lazy { SuppressionMatcher.collect(declaration, context) }
        val recordedFindings = mutableListOf<RecordedFinding>()
        val fileName = filePath.name

        for (prepared in applicableRules) {
            val descriptor = prepared.descriptor
            val factory = runtime.diagnostics.factoryFor(descriptor.ruleInstance.id) ?: continue
            val effectiveKtSeverity = factory.getEffectiveSeverity(context.languageVersionSettings) ?: continue
            val effectiveSeverity = effectiveKtSeverity.toDefektSeverity()

            // create a fresh rule instance per file to guarantee thread safety across parallel compilation
            val ruleInstance = descriptor.ruleProvider(descriptor.config)
            val findings = ruleInstance.visitFile(fileContext)
            if (findings.isEmpty()) continue

            val index = suppressionIndex.value
            for (finding in findings) {
                if (index.isSuppressed(finding, ruleInstance, descriptor, effectiveSeverity)) {
                    continue
                }
                if (prepared.suppressors.any { it.shouldSuppress(finding, fileContext) }) {
                    continue
                }

                val baselineId = BaselineId.of(
                    ruleId = descriptor.ruleInstance.id,
                    fileName = fileName,
                    signature = finding.entity.signature,
                )
                val baselined = runtime.baseline?.contains(baselineId) == true

                val loc = finding.entity.location
                recordedFindings.add(
                    RecordedFinding(
                        baselineId = baselineId,
                        ruleId = descriptor.ruleInstance.id,
                        ruleSetId = descriptor.ruleInstance.ruleSetId.value,
                        filePath = filePathKey,
                        fileName = fileName,
                        signature = finding.entity.signature,
                        message = finding.message,
                        line = loc.source.line,
                        column = loc.source.column,
                        endLine = loc.endSource.line,
                        endColumn = loc.endSource.column,
                        startOffset = loc.text.start,
                        endOffset = loc.text.end,
                        severity = effectiveSeverity,
                        baselined = baselined,
                    )
                )

                if (!baselined) {
                    val source = finding.entity.source ?: declaration.source
                    if (source != null) {
                        val renderedMessage = "${finding.message} [${descriptor.ruleInstance.id}]"
                        reporter.reportOn(source, factory, renderedMessage, context)
                    }
                }
            }
        }

        runtime.recordPassFindings(filePathKey, mppKind, recordedFindings)
    }

    private fun readSourceText(file: FirFile, sourceFile: KtSourceFile): CharSequence {
        if (sourceFile is KtInMemoryTextSourceFile) {
            return sourceFile.text
        }
        val lightSource = file.source as? KtLightSourceElement
        if (lightSource != null) {
            return lightSource.treeStructure.toString(lightSource.treeStructure.root)
        }
        return sourceFile.getContentsAsStream().use { stream ->
            stream.readBytes().toString(StandardCharsets.UTF_8)
        }
    }

    private fun relativePathString(filePath: Path, basePath: Path): String {
        val normalizedFile = filePath.toAbsolutePath().normalize()
        val normalizedBase = basePath.toAbsolutePath().normalize()
        val relative = normalizedFile.relativeToOrNull(normalizedBase) ?: normalizedFile
        return relative.toString().replace('\\', '/')
    }
}
