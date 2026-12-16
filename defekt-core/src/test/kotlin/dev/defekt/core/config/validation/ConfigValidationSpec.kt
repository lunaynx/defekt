package dev.defekt.core.config.validation

import dev.defekt.api.Notification.Level
import dev.defekt.api.RuleSetId
import dev.defekt.core.config.InvalidConfig
import dev.defekt.core.config.YamlConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.StringReader

class ConfigValidationSpec {

    private val baseline: YamlConfig = YamlConfig.load(
        StringReader(
            """
                config:
                  validation: true
                  warningsAsErrors: false
                  checkExhaustiveness: false
                  excludes: []
                style:
                  active: true
                  MagicNumber:
                    active: true
                    ignoreNumbers:
                      - "-1"
                      - "0"
                  UnusedImports:
                    active: true
            """.trimIndent()
        )
    )

    @Test
    fun `reports unknown properties with closest match suggestion`() {
        val userConfig = YamlConfig.load(
            StringReader(
                """
                    style:
                      MagicNumbr:
                        active: true
                """.trimIndent()
            )
        )

        val notifications = validateConfig(userConfig, baseline)

        assertThat(notifications).hasSize(1)
        assertThat(notifications.single().level).isEqualTo(Level.Error)
        assertThat(notifications.single().message).contains("Did you mean 'MagicNumber'?")
    }

    @Test
    fun `reports string where yaml array is expected`() {
        val userConfig = YamlConfig.load(
            StringReader(
                """
                    style:
                      MagicNumber:
                        ignoreNumbers: "1,2"
                """.trimIndent()
            )
        )

        val notifications = validateConfig(userConfig, baseline)

        assertThat(notifications).hasSize(1)
        assertThat(notifications.single().message).contains("should be a YAML array instead of a String")
    }

    @Test
    fun `reports deprecated properties as warnings or errors when warningsAsErrors is true`() {
        val deprecated = setOf(DeprecatedProperty("style", "MagicNumber", "oldFlag", "Use newFlag instead"))
        val userConfig = YamlConfig.load(
            StringReader(
                """
                    config:
                      warningsAsErrors: true
                    style:
                      MagicNumber:
                        oldFlag: true
                """.trimIndent()
            )
        )

        val notifications = validateConfig(userConfig, baseline, deprecatedProperties = deprecated)

        assertThat(notifications).hasSize(1)
        assertThat(notifications.single().level).isEqualTo(Level.Error)
        assertThat(notifications.single().message).contains("Property 'style>MagicNumber>oldFlag' is deprecated")
    }

    @Test
    fun `reports missing rules when checkExhaustiveness is enabled`() {
        val userConfig = YamlConfig.load(
            StringReader(
                """
                    config:
                      checkExhaustiveness: true
                    style:
                      active: true
                      MagicNumber:
                        active: true
                """.trimIndent()
            )
        )

        val notifications = validateConfig(
            config = userConfig,
            baseline = baseline,
            ruleSetIds = listOf(RuleSetId("style")),
        )

        assertThat(notifications).hasSize(1)
        assertThat(notifications.single().level).isEqualTo(Level.Warning)
        assertThat(notifications.single().message).contains("Rule 'UnusedImports' from the 'style' rule set is missing")
    }

    @Test
    fun `checkConfiguration throws InvalidConfig on validation errors unless validation is disabled`() {
        val invalid = YamlConfig.load(StringReader("unknownSection:\n  active: true\n"))
        assertThatThrownBy { checkConfiguration(invalid, baseline) }
            .isInstanceOf(InvalidConfig::class.java)
            .hasMessageContaining("invalid config property")

        val skipped = checkConfiguration(invalid, baseline, shouldValidate = false)
        assertThat(skipped).isEmpty()
    }
}
