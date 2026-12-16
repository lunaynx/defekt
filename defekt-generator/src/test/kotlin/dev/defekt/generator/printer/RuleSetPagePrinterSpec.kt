package dev.defekt.generator.printer

import dev.defekt.generator.util.createRuleSetPage
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class RuleSetPagePrinterSpec {

    @Test
    fun `prints the correct markdown format`() {
        val markdownString = RuleSetPagePrinter.print(createRuleSetPage())
        val expectedMarkdownString = checkNotNull(javaClass.getResourceAsStream("/RuleSet.md"))
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
        assertThat(markdownString).isEqualTo(expectedMarkdownString)
    }
}
