package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.valueOrDefault
import dev.defekt.api.valueOrNull
import dev.defekt.core.config.validation.DeprecatedRule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.StringReader
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

class YamlConfigSpec {

    @Test
    fun `loads nested yaml configuration values and coerces numeric types`() {
        val yaml = """
            style:
              active: true
              MagicNumber:
                active: true
                threshold: 5
                ratio: 2
                excludes:
                  - "**/test/**"
        """.trimIndent()

        val config = YamlConfig.load(StringReader(yaml))
        val ruleConfig = config.subConfig("style").subConfig("MagicNumber")

        assertThat(ruleConfig.valueOrDefault(Config.ACTIVE_KEY, false)).isTrue()
        assertThat(ruleConfig.valueOrNull<Long>("threshold")).isEqualTo(5L)
        assertThat(ruleConfig.valueOrNull<Double>("ratio")).isEqualTo(2.0)
        assertThat(ruleConfig.valueOrNull<List<String>>("excludes")).containsExactly("**/test/**")
    }

    @Test
    fun `rejects duplicate keys in yaml`() {
        val yaml = """
            style:
              active: true
              active: false
        """.trimIndent()

        assertThatThrownBy { YamlConfig.load(StringReader(yaml)) }
            .isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun `composite config prefers primary over fallback`() {
        val primary = YamlConfig.load(StringReader("style:\n  MagicNumber:\n    active: false\n"))
        val fallback = YamlConfig.load(StringReader("style:\n  MagicNumber:\n    active: true\n    max: 10\n"))

        val composite = CompositeConfig(primary, fallback)
        val ruleConfig = composite.subConfig("style").subConfig("MagicNumber")

        assertThat(ruleConfig.valueOrNull<Boolean>(Config.ACTIVE_KEY)).isFalse()
        assertThat(ruleConfig.valueOrNull<Int>("max")).isEqualTo(10)
    }

    @Test
    fun `all rules config activates non-deprecated rules and keeps deprecated rules inactive`() {
        val base = YamlConfig.load(StringReader("style:\n  DisabledRule:\n    active: false\n"))
        val allRules = AllRulesConfig(
            wrapped = base,
            deprecatedRules = setOf(DeprecatedRule("style", "OldRule", "Use NewRule")),
        )

        val style = allRules.subConfig("style")
        assertThat(style.subConfig("NewRule").valueOrNull<Boolean>(Config.ACTIVE_KEY)).isTrue()
        assertThat(style.subConfig("OldRule").valueOrNull<Boolean>(Config.ACTIVE_KEY)).isFalse()
        assertThat(style.subConfig("DisabledRule").valueOrNull<Boolean>(Config.ACTIVE_KEY)).isFalse()
    }

    @Test
    fun `default config provider loads bundled default config and copies to target path`(@TempDir tempDir: Path) {
        val provider = DefaultConfigProvider()
        val config = provider.load()

        assertThat(config.subConfig("config").valueOrDefault("validation", false)).isTrue()

        val destination = tempDir.resolve("nested/defekt.yml")
        provider.copy(destination)
        assertThat(destination.exists()).isTrue()
        assertThat(destination.readText()).contains("validation: true")
    }
}
