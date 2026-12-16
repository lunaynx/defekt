package dev.defekt.generator.collection

import dev.defekt.api.valuesWithReason
import dev.defekt.generator.collection.DefaultValue.Companion.of
import dev.defekt.generator.collection.exception.InvalidCodeExampleDocumentationException
import dev.defekt.generator.collection.exception.InvalidDocumentationException
import dev.defekt.generator.util.run
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class RuleCollectorSpec {

    private fun collect(code: String): List<Rule> = RuleCollector().run(code)

    @Test
    fun `collects no rules when no class is extended`() {
        val items = collect("class SomeRandomClass")
        assertThat(items).isEmpty()
    }

    @Test
    fun `collects no rules when no rule class is extended`() {
        val items = collect("class SomeRandomClass : SomeOtherClass")
        assertThat(items).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["Rule", "EmptyRule"])
    fun `throws when a class extends Rule but has no valid documentation`(rule: String) {
        val code = "class SomeRandomClass : $rule"
        assertThatExceptionOfType(InvalidDocumentationException::class.java)
            .isThrownBy { collect(code) }
    }

    @Test
    fun `collects the rule name and description`() {
        val code = """
            /**
             * description
             *
             * more...
             */
            class SomeRandomClass : Rule
        """.trimIndent()
        val items = collect(code)
        assertThat(items).hasSize(1)
        assertThat(items[0].name).isEqualTo("SomeRandomClass")
        assertThat(items[0].description).startsWith("description").contains("more...")
    }

    @Test
    fun `is not active by default`() {
        val code = """
            /**
             * description
             */
            class SomeRandomClass : Rule
        """.trimIndent()
        val items = collect(code)
        assertThat(items[0].defaultActivationStatus.active).isFalse()
    }

    @Test
    fun `is active by default with valid version`() {
        val code = """
            /**
             * description
             */
            @ActiveByDefault("1.12.123")
            class SomeRandomClass : Rule
        """.trimIndent()
        val items = collect(code)
        val defaultActivationStatus = items[0].defaultActivationStatus as Active
        assertThat(defaultActivationStatus.since).isEqualTo("1.12.123")
    }

    @Test
    fun `is active by default with named since`() {
        val code = """
            /**
             * description
             */
            @ActiveByDefault(since = "1.2.3")
            class SomeRandomClass : Rule
        """.trimIndent()
        val items = collect(code)
        val defaultActivationStatus = items[0].defaultActivationStatus as Active
        assertThat(defaultActivationStatus.since).isEqualTo("1.2.3")
    }

    @Test
    fun `is active by default with invalid version`() {
        val code = """
            /**
             * description
             */
            @ActiveByDefault("1.2.x")
            class SomeRandomClass : Rule
        """.trimIndent()
        assertThatExceptionOfType(InvalidDocumentationException::class.java).isThrownBy { collect(code) }
    }

    @Test
    fun `collects aliases and deprecation`() {
        val code = """
            /**
             * description
             */
            @Alias("RULE", "RULE2")
            @Deprecated("use other rule")
            class SomeRandomClass : Rule(Config.empty, "")
        """.trimIndent()
        val items = collect(code)
        assertThat(items[0].aliases).containsExactly("RULE", "RULE2")
        assertThat(items[0].deprecationMessage).isEqualTo("use other rule")
    }

    @Nested
    inner class `collects configuration options using annotation` {
        @Test
        fun `contains one configuration option with correct formatting`() {
            val code = """
                /**
                 * description
                 */
                class SomeRandomClass() : Rule {
                    @Configuration("description")
                    private val config: String by config("[A-Z$]")
                }
            """.trimIndent()
            val items = collect(code)
            assertThat(items[0].configurations).singleElement().isEqualTo(
                Configuration(
                    name = "config",
                    description = "description",
                    defaultValue = of("[A-Z$]"),
                    deprecated = null,
                )
            )
        }

        @Test
        fun `extracts Int, list, constant, fallback, transformed, and ValuesWithReason defaults`() {
            val code = """
                /**
                 * description
                 */
                class SomeRandomClass() : Rule {
                    @Configuration("int")
                    private val intVal: Int by config(1_999_000)

                    @Configuration("named")
                    private val namedVal: Int by config(defaultValue = DEFAULT_NUM)

                    @Configuration("list")
                    private val listVal: List<String> by config(listOf(DEFAULT_A, "b"))

                    @Configuration("empty")
                    private val emptyVal: List<String> by config(emptyList())

                    @Configuration("fallback")
                    private val fallbackVal: Int by configWithFallback(::intVal, 99)

                    @Configuration("transformed")
                    private val regexVal: Regex by config("[a-z]+") { it.toRegex() }

                    @Deprecated("use newVal")
                    @Configuration("vwr")
                    private val vwrVal: ValuesWithReason by config(valuesWithReason("a" to "reason a"))

                    companion object {
                        private const val DEFAULT_NUM = 42
                        private const val DEFAULT_A = "a"
                    }
                }
            """.trimIndent()
            val configs = collect(code)[0].configurations.associateBy { it.name }
            assertThat(configs["intVal"]?.defaultValue).isEqualTo(of(1_999_000))
            assertThat(configs["namedVal"]?.defaultValue).isEqualTo(of(42))
            assertThat(configs["listVal"]?.defaultValue).isEqualTo(of(listOf("a", "b")))
            assertThat(configs["emptyVal"]?.defaultValue).isEqualTo(of(emptyList()))
            assertThat(configs["fallbackVal"]?.defaultValue).isEqualTo(of(99))
            assertThat(configs["regexVal"]?.defaultValue).isEqualTo(of("[a-z]+"))
            assertThat(configs["vwrVal"]?.defaultValue).isEqualTo(of(valuesWithReason("a" to "reason a")))
            assertThat(configs["vwrVal"]?.deprecated).isEqualTo("use newVal")
        }

        @Test
        fun `fails if kdoc is used to define configuration`() {
            val code = """
                /**
                 * description
                 * @configuration config1 - description (default: `''`)
                 */
                class SomeRandomClass() : Rule
            """.trimIndent()
            assertThatExceptionOfType(InvalidDocumentationException::class.java).isThrownBy { collect(code) }
        }

        @Test
        fun `fails if config delegate is used without annotation`() {
            val code = """
                /**
                 * description
                 */
                class SomeRandomClass() : Rule {
                    private val config: String by config("")
                }
            """.trimIndent()
            assertThatExceptionOfType(InvalidDocumentationException::class.java).isThrownBy { collect(code) }
        }

        @Test
        fun `reports an error if fallback property is not a config property`() {
            val code = """
                /**
                 * description
                 */
                class SomeRandomClass() : Rule {
                    val prop: Int = 1
                    @Configuration("description")
                    private val config: Int by configWithFallback(::prop, 99)
                }
            """.trimIndent()
            assertThatThrownBy { collect(code) }
                .isInstanceOf(InvalidDocumentationException::class.java)
                .hasMessageContaining("delegate")
        }
    }

    @Test
    fun `contains compliant and noncompliant code examples`() {
        val code = """
            /**
             * description
             *
             * <noncompliant>
             * val one = 2
             * </noncompliant>
             *
             * <compliant>
             * val one = 1
             * </compliant>
             */
            class RandomClass : Rule
        """.trimIndent()
        val items = collect(code)
        assertThat(items[0].nonCompliantCodeExample).isEqualTo("val one = 2")
        assertThat(items[0].compliantCodeExample).isEqualTo("val one = 1")
    }

    @Test
    fun `fails on malformed noncompliant code example`() {
        val code = """
            /**
             * description
             *
             * <noncompliant>
             */
            class RandomClass : Rule
        """.trimIndent()
        assertThatExceptionOfType(InvalidCodeExampleDocumentationException::class.java)
            .isThrownBy { collect(code) }
    }
}
