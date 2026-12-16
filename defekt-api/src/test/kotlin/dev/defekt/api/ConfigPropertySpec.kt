package dev.defekt.api

import dev.defekt.api.testfixtures.TestConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class ConfigPropertySpec {

    @Test
    fun `uses default values when config is empty`() {
        val rule = SampleConfigRule(Config.empty)

        assertThat(rule.stringProp).isEqualTo("default")
        assertThat(rule.intProp).isEqualTo(42)
        assertThat(rule.boolProp).isTrue()
        assertThat(rule.listProp).containsExactly("a", "b")
        assertThat(rule.transformedProp).isEqualTo(84)
        assertThat(rule.fallbackNewProp).isEqualTo("newDefault")
    }

    @Test
    fun `reads configured values and applies transformer once`() {
        val rule = SampleConfigRule(
            TestConfig(
                "stringProp" to "custom",
                "intProp" to 7,
                "boolProp" to false,
                "listProp" to listOf("x"),
                "transformedProp" to 10,
                "valuesProp" to listOf(
                    "simple",
                    mapOf("value" to "mapped", "reason" to "because"),
                ),
            )
        )

        assertThat(rule.stringProp).isEqualTo("custom")
        assertThat(rule.intProp).isEqualTo(7)
        assertThat(rule.boolProp).isFalse()
        assertThat(rule.listProp).containsExactly("x")
        assertThat(rule.transformedProp).isEqualTo(20)
        assertThat(rule.valuesProp).containsExactly(
            ValueWithReason("simple", null),
            ValueWithReason("mapped", "because"),
        )
    }

    @Test
    fun `falls back to fallback property when primary key is missing`() {
        val rule = SampleConfigRule(TestConfig("legacyProp" to "fromLegacy"))

        assertThat(rule.fallbackNewProp).isEqualTo("fromLegacy")
    }

    @Test
    fun `rejects non-string entries in list config property`() {
        val rule = SampleConfigRule(TestConfig("listProp" to listOf(1, 2)))

        assertThatThrownBy { rule.listProp }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Only lists of strings are supported")
    }
}

private class SampleConfigRule(config: Config) : Rule(config, "Sample rule.") {
    val stringProp: String by config("default")
    val intProp: Int by config(42)
    val boolProp: Boolean by config(true)
    val listProp: List<String> by config(listOf("a", "b"))
    val transformedProp: Int by config(42) { it * 2 }
    val valuesProp: ValuesWithReason by config(valuesWithReason("init" to "reason"))
    val legacyProp: String by config("legacyDefault")
    val fallbackNewProp: String by configWithFallback(::legacyProp, "newDefault")
}
