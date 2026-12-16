package dev.defekt.api

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import kotlin.io.path.Path

class FindingSpec {

    @Test
    fun `rejects blank message`() {
        val entity = Entity(
            signature = "Test",
            location = Location(SourceLocation(1, 1), SourceLocation(1, 2), TextLocation(0, 1), Path("Test.kt")),
        )

        assertThatIllegalArgumentException().isThrownBy {
            Finding(entity, "   ")
        }
    }

    @Test
    fun `derives uppercase diagnostic name from rule name`() {
        val ruleName = RuleName("MagicNumber")

        assertThat(ruleName.value).isEqualTo("MagicNumber")
        assertThat(ruleName.diagnosticName).isEqualTo("MAGICNUMBER")
    }

    @Test
    fun `builds rule set from factories`() {
        val ruleSet = RuleSet(RuleSetId("style"), listOf(::DummyRule))

        assertThat(ruleSet.id.value).isEqualTo("style")
        assertThat(ruleSet.rules.keys).containsExactly(RuleName("DummyRule"))
    }
}

private class DummyRule(config: Config) : Rule(config, "Dummy rule.")
