package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.annotationsWithFqNames
import dev.defekt.fir.utils.hasAnnotation
import dev.defekt.fir.utils.isEnumClass
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isTopLevel
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule reports files, classes, interfaces, objects and enums which contain too many functions.
 * Each element can be configured with different thresholds.
 *
 * Too many functions indicate a violation of the single responsibility principle. Prefer extracting functionality
 * which clearly belongs together in separate parts of the code.
 */
@ActiveByDefault(since = "1.0.0")
class TooManyFunctions(config: Config) :
    Rule(
        config,
        "Too many functions inside a/an file/class/object/interface always indicate a violation of " +
            "the single responsibility principle. Maybe the file/class/object/interface wants to manage too " +
            "many things at once. Extract functionality which clearly belongs together.",
    ) {

    @Configuration("The maximum allowed functions per file")
    private val allowedFunctionsPerFile: Int by config(DEFAULT_THRESHOLD)

    @Configuration("The maximum allowed functions per class")
    private val allowedFunctionsPerClass: Int by config(DEFAULT_THRESHOLD)

    @Configuration("The maximum allowed functions per interface")
    private val allowedFunctionsPerInterface: Int by config(DEFAULT_THRESHOLD)

    @Configuration("The maximum allowed function per object")
    private val allowedFunctionsPerObject: Int by config(DEFAULT_THRESHOLD)

    @Configuration("The maximum allowed functions in enums")
    private val allowedFunctionsPerEnum: Int by config(DEFAULT_THRESHOLD)

    @Configuration("ignore deprecated functions")
    private val ignoreDeprecated: Boolean by config(false)

    @Configuration("ignore private functions")
    private val ignorePrivate: Boolean by config(false)

    @Configuration("ignore internal functions")
    private val ignoreInternal: Boolean by config(false)

    @Configuration("ignore overridden functions")
    private val ignoreOverridden: Boolean by config(false)

    @Configuration("ignore functions annotated with these annotations")
    private val ignoreAnnotatedFunctions: List<String> by config(emptyList())

    private var amountOfTopLevelFunctions: Int = 0

    override fun preVisit(root: FirFile) {
        amountOfTopLevelFunctions = 0
    }

    override fun postVisit(root: FirFile) {
        if (amountOfTopLevelFunctions > allowedFunctionsPerFile) {
            report(
                Finding(
                    Entity.from(root, fileContext),
                    "File '${root.name}' with '$amountOfTopLevelFunctions' functions detected. " +
                        "The maximum allowed functions per file is set to '$allowedFunctionsPerFile'",
                ),
            )
        }
        amountOfTopLevelFunctions = 0
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind == KtRealSourceElementKind &&
            namedFunction.isTopLevel &&
            !isIgnoredFunction(namedFunction)
        ) {
            amountOfTopLevelFunctions++
        }
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        val amount = calcFunctions(regularClass)
        when {
            regularClass.isInterface -> {
                if (amount > allowedFunctionsPerInterface) {
                    report(
                        Finding(
                            Entity.atName(regularClass, fileContext),
                            "Interface '${regularClass.name}' with '$amount' functions detected. " +
                                "The maximum allowed functions per interface is set to " +
                                "'$allowedFunctionsPerInterface'",
                        ),
                    )
                }
            }

            regularClass.isEnumClass -> {
                if (amount > allowedFunctionsPerEnum) {
                    report(
                        Finding(
                            Entity.atName(regularClass, fileContext),
                            "Enum class '${regularClass.name}' with '$amount' functions detected. " +
                                "The maximum allowed functions per enum class is set to " +
                                "'$allowedFunctionsPerEnum'",
                        ),
                    )
                }
            }

            regularClass.isObject -> {
                if (amount > allowedFunctionsPerObject) {
                    report(
                        Finding(
                            Entity.atName(regularClass, fileContext),
                            "Object '${regularClass.name}' with '$amount' functions detected. " +
                                "The maximum allowed functions per object is set to '$allowedFunctionsPerObject'",
                        ),
                    )
                }
            }

            else -> {
                if (amount > allowedFunctionsPerClass) {
                    report(
                        Finding(
                            Entity.atName(regularClass, fileContext),
                            "Class '${regularClass.name}' with '$amount' functions detected. " +
                                "The maximum allowed functions per class is set to '$allowedFunctionsPerClass'",
                        ),
                    )
                }
            }
        }
        super.visitRegularClass(regularClass)
    }

    // inspects direct source function declarations on the class or object
    @OptIn(DirectDeclarationsAccess::class)
    private fun calcFunctions(regularClass: FirRegularClass): Int =
        regularClass.declarations
            .filterIsInstance<FirNamedFunction>()
            .count { it.source?.kind == KtRealSourceElementKind && !isIgnoredFunction(it) }

    private fun isIgnoredFunction(function: FirNamedFunction): Boolean =
        when {
            ignoreDeprecated &&
                (function.hasAnnotation(KOTLIN_DEPRECATED, session) ||
                    function.hasAnnotation(JAVA_DEPRECATED, session)) -> true

            ignorePrivate && function.isPrivate -> true

            ignoreInternal && function.isInternal -> true

            ignoreOverridden && function.isOverride -> true

            ignoreAnnotatedFunctions.isNotEmpty() &&
                function.annotationsWithFqNames(session).any { (_, fqName) ->
                    fqName in ignoreAnnotatedFunctions || fqName.substringAfterLast('.') in ignoreAnnotatedFunctions
                } -> true

            else -> false
        }

    companion object {
        const val DEFAULT_THRESHOLD = 11
        private const val KOTLIN_DEPRECATED = "kotlin.Deprecated"
        private const val JAVA_DEPRECATED = "java.lang.Deprecated"
    }
}
