package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.hasModifier
import dev.defekt.rules.naming.util.isExcludedClassOrObject
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports constructor parameter names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
class ConstructorParameterNaming(config: Config) :
    Rule(config, "Constructor parameter names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val parameterPattern: Regex by config("[a-z][A-Za-z0-9]*") { it.toRegex() }

    @Configuration("naming pattern")
    private val privateParameterPattern: Regex by config("[a-z][A-Za-z0-9]*") { it.toRegex() }

    @Configuration("ignores variables in classes which match this regex")
    private val excludeClassPattern: Regex by config("$^") { it.toRegex() }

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

    override fun visitConstructor(constructor: FirConstructor) {
        super.visitConstructor(constructor)

        if (constructor.valueParameters.isEmpty()) {
            return
        }
        if (classStack.lastOrNull().isExcludedClassOrObject(excludeClassPattern)) {
            return
        }

        for (parameter in constructor.valueParameters) {
            checkParameter(parameter)
        }
    }

    private fun checkParameter(parameter: FirValueParameter) {
        val source = parameter.source
        if (source?.kind !is KtRealSourceElementKind || parameter.name.isSpecial) {
            return
        }
        val tree = lightTree
        if (tree != null && tree.hasModifier(source.lighterASTNode, KtTokens.OVERRIDE_KEYWORD)) {
            return
        }

        val identifier = parameter.name.asString()
        val isPrivate = tree != null && tree.hasModifier(source.lighterASTNode, KtTokens.PRIVATE_KEYWORD)
        if (isPrivate) {
            if (!identifier.matches(privateParameterPattern)) {
                report(
                    Finding(
                        Entity.from(parameter, fileContext),
                        message = "Constructor private parameter names should match the pattern: " +
                            "$privateParameterPattern",
                    ),
                )
            }
        } else if (!identifier.matches(parameterPattern)) {
            report(
                Finding(
                    Entity.from(parameter, fileContext),
                    message = "Constructor parameter names should match the pattern: $parameterPattern",
                ),
            )
        }
    }
}
