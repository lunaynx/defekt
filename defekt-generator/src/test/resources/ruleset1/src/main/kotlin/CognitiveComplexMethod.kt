package ruleset1

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config

/**
 * Description.
 */
class CognitiveComplexMethod(config: Config = Config.empty) :
    Rule(config, "Prefer splitting up complex methods into smaller, easier to understand methods.") {

    @Configuration("Maximum Cognitive Complexity allowed for a method.")
    private val allowedComplexity: Int by config(defaultValue = 15)
}
