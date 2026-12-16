package dev.defekt.test

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleName
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.config.AnalysisFlags
import org.jetbrains.kotlin.config.ExplicitApiMode
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.types.isString
import org.junit.jupiter.api.Test

class RuleLintSpec {

    private class StringPropertyRule(
        config: Config = Config.empty,
        override val ruleName: RuleName = RuleName("StringProperty"),
    ) : Rule(config, "Flags String properties.") {
        override fun visitProperty(property: FirProperty) {
            super.visitProperty(property)
            if (property.returnTypeRef.coneType.isString) {
                report(property, "String property '${property.name}' is disallowed.")
            }
        }
    }

    @Test
    fun `lints Kotlin code with full K2 FIR type resolution`() {
        val findings = StringPropertyRule().lint(
            """
                val inferred = listOf("a").first()
                val number = 42
            """.trimIndent()
        )

        assertThat(findings).hasSize(1)
        assertThat(findings.single().message).isEqualTo("String property 'inferred' is disallowed.")
    }

    @Test
    fun `resolves symbols from dependencies and Java sources without linting dependencies`() {
        val findings = StringPropertyRule().lint(
            content = """
                package sample

                val value = fromDep(JavaBox().label())
            """.trimIndent(),
            """
                package sample

                val depString = "ignored"
                fun fromDep(input: String): String = input
            """.trimIndent(),
            javaSources = mapOf(
                "sample/JavaBox.java" to """
                    package sample;

                    public class JavaBox {
                        public String label() { return "box"; }
                    }
                """.trimIndent(),
            ),
        )

        assertThat(findings).hasSize(1)
        assertThat(findings.single().message).isEqualTo("String property 'value' is disallowed.")
    }

    @Test
    fun `honors @Suppress variants and configured aliases`() {
        val rule = StringPropertyRule(TestConfig(Config.ALIASES_KEY to listOf("LegacyStringRule")))

        val findings = rule.lint(
            """
                @Suppress("StringProperty")
                val a = "one"

                @Suppress("defekt.StringProperty")
                val b = "two"

                @Suppress("detekt.StringProperty")
                val c = "three"

                @Suppress("LegacyStringRule")
                val d = "four"

                @SuppressWarnings("StringProperty")
                val e = "five"

                val f = "reported"
            """.trimIndent()
        )

        assertThat(findings).hasSize(1)
        assertThat(findings.single().message).isEqualTo("String property 'f' is disallowed.")
    }

    @Test
    fun `does not suppress ForbiddenSuppress`() {
        val rule = StringPropertyRule(ruleName = RuleName("ForbiddenSuppress"))

        val findings = rule.lint(
            """
                @Suppress("ForbiddenSuppress")
                val a = "still reported"
            """.trimIndent()
        )

        assertThat(findings).hasSize(1)
    }

    @Test
    fun `passes custom LanguageVersionSettings to rule context`() {
        var observedMode: ExplicitApiMode? = null
        val rule = object : Rule(Config.empty, "Captures explicit API mode.") {
            override val ruleName: RuleName = RuleName("ExplicitApiCapture")

            override fun visitProperty(property: FirProperty) {
                observedMode = languageVersionSettings.getFlag(AnalysisFlags.explicitApiMode)
            }
        }

        val _ = rule.lint(
            content = "public val x: Int = 1",
            languageVersionSettings = FakeLanguageVersionSettings(ExplicitApiMode.STRICT),
        )

        assertThat(observedMode).isEqualTo(ExplicitApiMode.STRICT)
    }
}
