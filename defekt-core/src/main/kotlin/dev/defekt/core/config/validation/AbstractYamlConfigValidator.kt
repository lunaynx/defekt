package dev.defekt.core.config.validation

import dev.defekt.api.Config
import dev.defekt.api.ConfigValidator
import dev.defekt.api.Notification
import dev.defekt.api.valueOrDefault
import dev.defekt.core.config.YamlConfig

/**
 * Base [ConfigValidator] for validators operating on a [YamlConfig].
 */
abstract class AbstractYamlConfigValidator : ConfigValidator {

    override fun validate(config: Config): Collection<Notification> {
        require(config is YamlConfig) {
            val yamlConfigClass = YamlConfig::class.simpleName
            val actualClass = config.javaClass.simpleName
            "Only supported config is the $yamlConfigClass. Actual type is $actualClass"
        }
        val settings = ValidationSettings(
            checkExhaustiveness = config.subConfig("config").valueOrDefault("checkExhaustiveness", false),
        )
        return validate(config, settings)
    }

    abstract fun validate(configToValidate: YamlConfig, settings: ValidationSettings): Collection<Notification>
}
