package dev.defekt.generator.collection

import dev.defekt.generator.collection.DefaultValue.Companion.of
import dev.defekt.generator.collection.exception.InvalidDocumentationException
import dev.defekt.generator.util.run
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class RuleSetProviderCollectorSpec {

    private fun collect(code: String): List<RuleSetProvider> = RuleSetProviderCollector().run(code)

    @Test
    fun `collects no rulesets for unrelated classes`() {
        val code = """
            package foo

            class SomeRandomClass : SomeOtherClass
        """.trimIndent()
        assertThat(collect(code)).isEmpty()
    }

    @Test
    fun `collects a RuleSetProvider with listOf rules and configurations`() {
        val code = """
            package foo

            /**
             * This is a description
             */
            @ActiveByDefault("1.0.0")
            class TestProvider : RuleSetProvider {
                override val ruleSetId = RuleSetId("test")

                override fun instance(): RuleSet = RuleSet(
                    ruleSetId,
                    listOf(
                        ::TestRule,
                        ::SecondRule,
                    ),
                )

                companion object {
                    @Configuration("bool description")
                    val aBool by ruleSetConfig(true)

                    @Deprecated("use something else")
                    @Configuration("string description")
                    val aString by ruleSetConfig("a")
                }
            }
        """.trimIndent()

        val providers = collect(code)
        assertThat(providers).hasSize(1)
        val provider = providers[0]
        assertThat(provider.name).isEqualTo("test")
        assertThat(provider.description).isEqualTo("This is a description")
        assertThat(provider.defaultActivationStatus.active).isTrue()
        assertThat(provider.rules).containsExactly("TestRule", "SecondRule")
        assertThat(provider.configuration).hasSize(2)
        assertThat(provider.configuration[0].defaultValue).isEqualTo(of(true))
        assertThat(provider.configuration[1].deprecated).isEqualTo("use something else")
    }

    @Test
    fun `collects a RuleSetProvider with mapOf rules`() {
        val code = """
            package foo

            /**
             * Map-based provider
             */
            class MapProvider : DefaultRuleSetProvider {
                override val ruleSetId = RuleSetId("mapped")

                override fun instance(): RuleSet = RuleSet(
                    ruleSetId,
                    mapOf(
                        RuleName("FirstRule") to ::FirstRule,
                        RuleName("SecondRule") to ::SecondRule,
                    ),
                )
            }
        """.trimIndent()

        val provider = collect(code).single()
        assertThat(provider.name).isEqualTo("mapped")
        assertThat(provider.defaultActivationStatus.active).isFalse()
        assertThat(provider.rules).containsExactly("FirstRule", "SecondRule")
    }

    @Test
    fun `throws when RuleSetProvider is missing documentation`() {
        val code = """
            package foo

            class TestProvider : RuleSetProvider {
                override val ruleSetId = RuleSetId("test")

                override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::TestRule))
            }
        """.trimIndent()
        assertThatExceptionOfType(InvalidDocumentationException::class.java)
            .isThrownBy { collect(code) }
    }

    @Test
    fun `throws when RuleSetProvider has unsupported configuration default`() {
        val code = """
            package foo

            /**
             * description
             */
            class TestProvider : RuleSetProvider {
                override val ruleSetId = RuleSetId("ruleSetId")

                override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::RuleName))

                companion object {
                    @Configuration("a description")
                    val aConfig by ruleSetConfig(listOf("a"))
                }
            }
        """.trimIndent()
        assertThatThrownBy { collect(code) }
            .isInstanceOf(InvalidDocumentationException::class.java)
            .hasMessageContaining("""Unsupported default value format 'listOf("a")'""")
    }
}
