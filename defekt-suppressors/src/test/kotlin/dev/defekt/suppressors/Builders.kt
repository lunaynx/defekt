package dev.defekt.suppressors

import dev.defekt.api.Config
import dev.defekt.api.DefektFileContext
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.testfixtures.TestConfig
import org.jetbrains.kotlin.fir.FirElement

internal fun buildRule(vararg pairs: Pair<String, Any>): Rule = TestRule(TestConfig(*pairs))

internal fun buildFinding(element: FirElement?, context: DefektFileContext): Finding {
    val entity = if (element != null) {
        Entity.from(element, context)
    } else {
        Entity(signature = "none", location = context.locationOf(0, 0), source = null, element = null)
    }
    return Finding(entity, "Test finding message")
}

private class TestRule(config: Config) : Rule(config, "Test rule description")
