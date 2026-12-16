package dev.defekt.compiler

import dev.defekt.api.RuleName
import dev.defekt.api.Severity
import dev.defekt.core.RuleDescriptor
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactory1
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.KtDiagnosticsContainer
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.rendering.CommonRenderers
import org.jetbrains.kotlin.diagnostics.Severity as KtSeverity

/**
 * Dynamic [KtDiagnosticsContainer] creating one [KtDiagnosticFactory1] per active defekt rule.
 *
 * Each diagnostic factory uses the rule's uppercase [RuleName.diagnosticName] so Kotlin's native
 * `@Suppress` and `-Xwarning-level=<NAME>:error|warning|disabled` mechanisms recognize it.
 */
class DefektDiagnostics(descriptors: List<RuleDescriptor>) : KtDiagnosticsContainer() {

    private val factoriesByRuleId: Map<String, KtDiagnosticFactory1<String>>
    private val uniqueFactories: List<KtDiagnosticFactory1<String>>

    private val rendererFactoryInstance: BaseDiagnosticRendererFactory = object : BaseDiagnosticRendererFactory() {
        override val MAP: KtDiagnosticFactoryToRendererMap by KtDiagnosticFactoryToRendererMap("DefektDiagnostics") { map ->
            for (factory in uniqueFactories) {
                map.put(factory, "{0}", CommonRenderers.STRING)
            }
        }
    }

    init {
        val byKey = LinkedHashMap<Pair<String, KtSeverity>, KtDiagnosticFactory1<String>>()
        val byRuleId = LinkedHashMap<String, KtDiagnosticFactory1<String>>()

        for (descriptor in descriptors) {
            val ruleName = RuleName(descriptor.ruleInstance.id.substringBefore("/"))
            // avoid matching kotlinc's native @Suppress("ForbiddenSuppress") check during pending diagnostic commit
            val diagnosticName = if (ruleName.value.equals("ForbiddenSuppress", ignoreCase = true)) {
                "DEFEKT_FORBIDDEN_SUPPRESS"
            } else {
                ruleName.diagnosticName
            }
            val ktSeverity = descriptor.ruleInstance.severity.toKtSeverity()
            val factory = byKey.getOrPut(diagnosticName to ktSeverity) {
                KtDiagnosticFactory1(
                    name = diagnosticName,
                    severity = ktSeverity,
                    defaultPositioningStrategy = SourceElementPositioningStrategies.DEFAULT,
                    psiType = PsiElement::class,
                    rendererFactory = rendererFactoryInstance,
                )
            }
            byRuleId[descriptor.ruleInstance.id] = factory
        }

        factoriesByRuleId = byRuleId
        uniqueFactories = byKey.values.toList()
    }

    override fun getRendererFactory(): BaseDiagnosticRendererFactory = rendererFactoryInstance

    /**
     * Returns the dynamic [KtDiagnosticFactory1] registered for [ruleId], or `null` if none exists.
     */
    fun factoryFor(ruleId: String): KtDiagnosticFactory1<String>? = factoriesByRuleId[ruleId]
}

internal fun Severity.toKtSeverity(): KtSeverity =
    when (this) {
        Severity.Error -> KtSeverity.ERROR
        Severity.Warning -> KtSeverity.WARNING
        Severity.Info -> KtSeverity.INFO
    }

internal fun KtSeverity.toDefektSeverity(): Severity =
    when (this) {
        KtSeverity.ERROR -> Severity.Error
        KtSeverity.INFO -> Severity.Info
        KtSeverity.WARNING, KtSeverity.FIXED_WARNING, KtSeverity.STRONG_WARNING -> Severity.Warning
    }
