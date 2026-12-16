package dev.defekt.compiler

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.Severity
import dev.defekt.api.valueOrDefault
import dev.defekt.core.RuleDescriptor
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirAnnotationContainer
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.unwrapVarargValue
import org.jetbrains.kotlin.fir.analysis.collectors.AbstractDiagnosticCollector
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.findArgumentByName
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import java.util.IdentityHashMap
import java.util.Locale

private const val FORBIDDEN_SUPPRESS_RULE_NAME = "ForbiddenSuppress"
private val suppressWarningsClassId = ClassId(FqName("java.lang"), Name.identifier("SuppressWarnings"))
private val valueArgName = Name.identifier("value")

/**
 * Per-file index of `@Suppress` and `@SuppressWarnings` annotations collected in a single FIR walk.
 */
internal class FileSuppressionIndex(
    private val fileLevelNames: Set<String>,
    private val byElement: IdentityHashMap<FirElement, Set<String>>,
    private val byRange: List<Pair<IntRange, Set<String>>>,
    private val allWarningsSuppressed: Boolean,
    private val allErrorsSuppressed: Boolean,
    private val allInfosSuppressed: Boolean,
) {

    /**
     * Returns all normalized uppercase suppression names active at [finding]'s location or element.
     */
    fun activeNamesFor(finding: Finding): Set<String> {
        val active = linkedSetOf<String>()
        active.addAll(fileLevelNames)
        finding.entity.element?.let { element ->
            byElement[element]?.let(active::addAll)
        }
        val textRange = finding.entity.location.text
        for ((range, names) in byRange) {
            if (textRange.start >= range.first && textRange.end <= range.last) {
                active.addAll(names)
            }
        }
        return active
    }

    /**
     * Returns `true` when [finding] is suppressed for [rule] and [descriptor] at [severity].
     */
    fun isSuppressed(
        finding: Finding,
        rule: Rule,
        descriptor: RuleDescriptor,
        severity: Severity,
    ): Boolean {
        if (isForbiddenSuppress(rule, descriptor)) {
            return false
        }
        if (isSeverityWideSuppressed(severity)) {
            return true
        }
        val active = activeNamesFor(finding)
        if (active.isEmpty()) {
            return false
        }
        if ("ALL" in active) {
            return true
        }
        when (severity) {
            Severity.Warning -> if ("WARNINGS" in active) return true
            Severity.Error -> if ("ERRORS" in active) return true
            Severity.Info -> if ("INFOS" in active) return true
        }
        val matchingKeys = SuppressionMatcher.suppressionKeysFor(rule, descriptor)
        return active.any { it in matchingKeys }
    }

    private fun isSeverityWideSuppressed(severity: Severity): Boolean =
        when (severity) {
            Severity.Warning -> allWarningsSuppressed
            Severity.Error -> allErrorsSuppressed
            Severity.Info -> allInfosSuppressed
        }

    private fun isForbiddenSuppress(rule: Rule, descriptor: RuleDescriptor): Boolean =
        rule.ruleName.value.equals(FORBIDDEN_SUPPRESS_RULE_NAME, ignoreCase = true) ||
            descriptor.ruleInstance.id.substringBefore("/").equals(FORBIDDEN_SUPPRESS_RULE_NAME, ignoreCase = true)
}

/**
 * Collects enclosing `@Suppress` / `@SuppressWarnings` scopes for a [FirFile] and computes
 * normalized suppression identifiers for defekt rules.
 */
internal object SuppressionMatcher {

    /**
     * Walks [file] once to build a [FileSuppressionIndex] seeded with file-level [context] suppressions.
     */
    fun collect(file: FirFile, context: CheckerContext): FileSuppressionIndex {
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

        return FileSuppressionIndex(
            fileLevelNames = fileLevel,
            byElement = byElement,
            byRange = byRange,
            allWarningsSuppressed = context.allWarningsSuppressed,
            allErrorsSuppressed = context.allErrorsSuppressed,
            allInfosSuppressed = context.allInfosSuppressed,
        )
    }

    /**
     * Computes all normalized uppercase suppression keys matching [rule] and [descriptor].
     */
    fun suppressionKeysFor(rule: Rule, descriptor: RuleDescriptor): Set<String> {
        val ruleSetUpper = descriptor.ruleInstance.ruleSetId.value.uppercase(Locale.ROOT)
        val keys = linkedSetOf(
            ruleSetUpper,
            "DEFEKT.$ruleSetUpper",
            "DEFEKT:$ruleSetUpper",
            "DETEKT.$ruleSetUpper",
            "DETEKT:$ruleSetUpper",
        )

        val ruleNames = linkedSetOf<String>()
        ruleNames.add(rule.ruleName.value)
        ruleNames.add(descriptor.ruleInstance.id)
        ruleNames.add(descriptor.ruleInstance.id.substringBefore("/"))
        rule.javaClass.getAnnotation(Alias::class.java)?.values?.forEach(ruleNames::add)
        descriptor.config.valueOrDefault(Config.ALIASES_KEY, emptyList<String>()).forEach(ruleNames::add)

        for (rawName in ruleNames) {
            val upper = rawName.uppercase(Locale.ROOT)
            keys.add(upper)
            keys.add("$ruleSetUpper.$upper")
            keys.add("$ruleSetUpper:$upper")
            keys.add("DEFEKT.$upper")
            keys.add("DEFEKT:$upper")
            keys.add("DEFEKT.$ruleSetUpper.$upper")
            keys.add("DEFEKT:$ruleSetUpper:$upper")
            keys.add("DETEKT.$upper")
            keys.add("DETEKT:$upper")
            keys.add("DETEKT.$ruleSetUpper.$upper")
            keys.add("DETEKT:$ruleSetUpper:$upper")
        }
        return keys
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
}
