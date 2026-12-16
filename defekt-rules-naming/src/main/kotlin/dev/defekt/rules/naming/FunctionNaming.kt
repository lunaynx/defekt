package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isExcludedClassOrObject
import dev.defekt.rules.naming.util.rawIdentifierText
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * Reports function names that do not follow the specified naming convention.
 * One exception are factory functions used to create instances of classes.
 * These factory functions can have the same name as the class being created.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("FunctionName")
class FunctionNaming(config: Config) :
    Rule(config, "Function names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val functionPattern: Regex by config("[a-z][a-zA-Z0-9]*", String::toRegex)

    @Configuration("ignores functions in classes which match this regex")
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

        if (namedFunction.source?.kind !is KtRealSourceElementKind || namedFunction.isOverride) {
            return
        }

        // preserve raw backticks so patterns like ^`.+`$ match backtick-quoted names
        val functionName = namedFunction.rawIdentifierText(lightTree) ?: namedFunction.name.asString()
        if (!classStack.lastOrNull().isExcludedClassOrObject(excludeClassPattern) &&
            !functionName.matches(functionPattern) &&
            functionName != namedFunction.explicitReturnTypeName()
        ) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    message = "Function names should match the pattern: $functionPattern",
                ),
            )
        }
    }

    private fun FirNamedFunction.explicitReturnTypeName(): String? {
        if (returnTypeRef.source?.kind !is KtRealSourceElementKind) {
            return null
        }
        return returnTypeRef.coneTypeOrNull?.classId?.shortClassName?.asString()
    }

    companion object {
        const val FUNCTION_PATTERN = "functionPattern"
        const val EXCLUDE_CLASS_PATTERN = "excludeClassPattern"
    }
}
