package ruleset2

import dev.defekt.api.Config
import dev.defekt.api.Rule

/**
 * Description.
 */
@Deprecated("Use structured concurrency instead.")
class GlobalCoroutineUsage(config: Config = Config.empty) :
    Rule(config, "The usage of the `GlobalScope` instance is highly discouraged.")
