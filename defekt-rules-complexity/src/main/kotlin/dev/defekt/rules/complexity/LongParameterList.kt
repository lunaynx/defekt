package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.FirAnnotationExcluder
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter

/**
 * Reports functions and constructors which have more parameters than a certain threshold.
 */
@ActiveByDefault(since = "1.0.0")
class LongParameterList(config: Config) :
    Rule(
        config,
        "The more parameters a function has the more complex it is. Long parameter lists are often " +
            "used to control complex algorithms and violate the Single Responsibility Principle. " +
            "Prefer functions with short parameter lists.",
    ) {

    @Configuration("number of function parameters required to trigger the rule")
    private val allowedFunctionParameters: Int by config(DEFAULT_ALLOWED_FUNCTION_PARAMETERS)

    @Configuration("number of constructor parameters required to trigger the rule")
    private val allowedConstructorParameters: Int by config(DEFAULT_ALLOWED_CONSTRUCTOR_PARAMETERS)

    @Configuration("ignore parameters that have a default value")
    private val ignoreDefaultParameters: Boolean by config(false)

    @Configuration("ignore long constructor parameters list for data classes")
    private val ignoreDataClasses: Boolean by config(true)

    @Configuration(
        "ignore the annotated parameters for the count (e.g. `fun foo(@Value bar: Int)` would not be counted",
    )
    private val ignoreAnnotatedParameter: List<Regex> by config(emptyList<String>()) { list ->
        list.map { it.replace(".", "\\.").replace("*", ".*").toRegex() }
    }

    private var annotationExcluder: FirAnnotationExcluder? = null
    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun preVisit(root: FirFile) {
        annotationExcluder = FirAnnotationExcluder(session, ignoreAnnotatedParameter)
        enclosingClasses.clear()
    }

    override fun postVisit(root: FirFile) {
        annotationExcluder = null
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind == KtRealSourceElementKind) {
            checkLongParameterList(namedFunction, allowedFunctionParameters, "function ${namedFunction.name}")
        }
        super.visitNamedFunction(namedFunction)
    }

    override fun visitConstructor(constructor: FirConstructor) {
        if (constructor.source?.kind == KtRealSourceElementKind) {
            val owner = enclosingClasses.lastOrNull()
            if (owner == null || !(ignoreDataClasses && owner.isData)) {
                checkLongParameterList(constructor, allowedConstructorParameters, "constructor")
            }
        }
        super.visitConstructor(constructor)
    }

    private fun FirValueParameter.isIgnored(): Boolean =
        annotationExcluder?.shouldExclude(this) == true

    private fun checkLongParameterList(function: FirFunction, maximumAllowedParameter: Int, identifier: String) {
        if (function.isOverride) return
        val parameterCount = function.valueParameters.countParameterList()

        if (parameterCount > maximumAllowedParameter) {
            val parameterPrint = function.valueParameters.joinToString(separator = ", ") { param ->
                val typeText = lightTree?.sourceTextOf(param.returnTypeRef)?.trim() ?: ""
                "${param.name}: $typeText"
            }

            val paramListNode = function.source?.lighterASTNode?.let { node ->
                lightTree?.firstChildOfType(node, KtNodeTypes.VALUE_PARAMETER_LIST)
            }
            val entity = if (paramListNode != null) {
                Entity(
                    signature = fileContext.signatureOf(function),
                    location = fileContext.locationOf(paramListNode),
                    source = fileContext.sourceElementOf(paramListNode),
                    element = function,
                )
            } else {
                Entity.from(function, fileContext)
            }

            report(
                Finding(
                    entity,
                    "The $identifier($parameterPrint) has too many parameters. " +
                        "The current maximum allowed parameters are $maximumAllowedParameter.",
                ),
            )
        }
    }

    private fun List<FirValueParameter>.countParameterList(): Int {
        val preFilteredParameters = filter { !it.isIgnored() }
        return if (ignoreDefaultParameters) {
            preFilteredParameters.count { it.defaultValue == null }
        } else {
            preFilteredParameters.size
        }
    }

    companion object {
        private const val DEFAULT_ALLOWED_FUNCTION_PARAMETERS = 5
        private const val DEFAULT_ALLOWED_CONSTRUCTOR_PARAMETERS = 6
    }
}
