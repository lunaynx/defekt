package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer

/**
 * Reports empty `init` expressions. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyInitBlock(config: Config) : EmptyRule(config) {

    override fun visitAnonymousInitializer(anonymousInitializer: FirAnonymousInitializer) {
        super.visitAnonymousInitializer(anonymousInitializer)
        checkBlock(anonymousInitializer.body)
    }
}
