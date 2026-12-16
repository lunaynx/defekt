package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.Severity
import dev.defekt.core.resolveRules
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.StringReader

class SeverityResolverSpec {

    @Test
    fun `resolves severity using cli override then rule then ruleset then default warning`() {
        val config = YamlConfig.load(
            StringReader(
                """
                    style:
                      severity: info
                      RuleWithRuleSeverity:
                        active: true
                        severity: error
                      RuleWithRulesetSeverity:
                        active: true
                    bugs:
                      DefaultRule:
                        active: true
                """.trimIndent()
            )
        )

        val resolver = SeverityResolver(
            cliOverrides = mapOf("RuleWithRulesetSeverity" to Severity.Error),
        )

        assertThat(resolver.resolve("RuleWithRuleSeverity", config.subConfig("style").subConfig("RuleWithRuleSeverity")))
            .isEqualTo(Severity.Error)
        assertThat(
            resolver.resolve("RuleWithRulesetSeverity", config.subConfig("style").subConfig("RuleWithRulesetSeverity"))
        ).isEqualTo(Severity.Error)
        assertThat(resolver.resolve("DefaultRule", config.subConfig("bugs").subConfig("DefaultRule")))
            .isEqualTo(Severity.Warning)
    }

    @Test
    fun `promotes all rules to error with allErrors and downgrades with ignoreFailures`() {
        val ruleConfig = Config.empty

        val promoted = SeverityResolver(allErrors = true).resolve("AnyRule", ruleConfig)
        assertThat(promoted).isEqualTo(Severity.Error)

        val downgraded = SeverityResolver(
            cliOverrides = mapOf("AnyRule" to Severity.Error),
            ignoreFailures = true,
        ).resolve("AnyRule", ruleConfig)
        assertThat(downgraded).isEqualTo(Severity.Warning)
    }

    @Test
    fun `resolveRules binds configured and unconfigured rules from providers`() {
        val config = YamlConfig.load(
            StringReader(
                """
                    sample:
                      active: true
                      SampleRule:
                        active: true
                        severity: error
                """.trimIndent()
            )
        )
        val provider = object : RuleSetProvider {
            override val ruleSetId: RuleSetId = RuleSetId("sample")
            override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::SampleRule))
        }

        val resolved = resolveRules(listOf(provider), config)

        assertThat(resolved).hasSize(1)
        val descriptor = resolved.single()
        assertThat(descriptor.ruleInstance.id).isEqualTo("SampleRule")
        assertThat(descriptor.ruleInstance.active).isTrue()
        assertThat(descriptor.ruleInstance.severity).isEqualTo(Severity.Error)
    }
}

private class SampleRule(config: Config) : Rule(config, "Sample rule.")
