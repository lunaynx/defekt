package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isExcludedClass
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports function parameter names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
class FunctionParameterNaming(config: Config) :
    Rule(config, "Function parameter names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val parameterPattern: Regex by config("[a-z][A-Za-z0-9]*", String::toRegex)

    @Configuration("ignores variables in classes which match this regex")
    private val excludeClassPattern: Regex by config("$^", String::toRegex)

    private val classStack = ArrayDeque<FirClass>()

    override fun preVisit(root: FirFile) {
        classStack.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        classStack.addLast(regularClass)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = classStack.removeLast()
        }
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        classStack.addLast(anonymousObject)
        try {
            super.visitAnonymousObject(anonymousObject)
        } finally {
            val _ = classStack.removeLast()
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (namedFunction.source?.kind !is KtRealSourceElementKind ||
            namedFunction.isOverride ||
            classStack.lastOrNull().isExcludedClass(excludeClassPattern)
        ) {
            return
        }

        for (parameter in namedFunction.valueParameters) {
            if (parameter.source?.kind !is KtRealSourceElementKind || parameter.name.isSpecial) {
                continue
            }
            val identifier = parameter.name.asString()
            if (!identifier.matches(parameterPattern)) {
                report(
                    Finding(
                        Entity.from(parameter, fileContext),
                        message = "Function parameter names should match the pattern: $parameterPattern",
                    ),
                )
            }
        }
    }
}
