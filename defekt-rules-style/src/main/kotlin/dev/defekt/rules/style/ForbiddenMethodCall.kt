package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.FirFunctionMatcher.Companion.fromFunctionSignature
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.directOverriddenSymbolsSafe
import org.jetbrains.kotlin.fir.analysis.checkers.unsubstitutedScope
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirCallableReferenceAccess
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertyAccessorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.isNullableAny
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.unwrapFakeOverridesOrDelegated
import org.jetbrains.kotlin.name.Name
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports all method or constructor invocations that are forbidden.
 *
 * This rule allows to set a list of forbidden [methods] or constructors. This can be used to discourage the use
 * of unstable, experimental or deprecated methods, especially for methods imported from external libraries.
 *
 * <noncompliant>
 * fun main() {
 *     println()
 *     val myPrintln : () -> Unit = ::println
 *     kotlin.io.print("Hello, World!")
 * }
 * </noncompliant>
 */
class ForbiddenMethodCall(config: Config) :
    Rule(
        config,
        "Mark forbidden methods. A forbidden method could be an invocation of an unstable / experimental " +
            "method and hence you might want to mark it as forbidden in order to get warned about the usage.",
    ) {

    @Configuration(
        "List of fully qualified method signatures which are forbidden. " +
            "Methods can be defined without full signature (i.e. `java.time.LocalDate.now`) which will report " +
            "calls of all methods with this name or with full signature " +
            "(i.e. `java.time.LocalDate(java.time.Clock)`) which would report only call " +
            "with this concrete signature. If you want to forbid an extension function like " +
            "`fun String.hello(a: Int)` you should add the receiver parameter as the first parameter like this: " +
            "`hello(kotlin.String, kotlin.Int)`. To forbid constructor calls you need to define them with `<init>`, " +
            "for example `java.util.Date.<init>`. To forbid calls involving type parameters, omit them, for example " +
            "`fun hello(args: Array<Any>)` is referred to as simply `hello(kotlin.Array)`. To forbid calls " +
            "involving varargs for example `fun hello(vararg args: String)` you need to define it like " +
            "`hello(vararg String)`. To forbid methods from the companion object reference the Companion class, for " +
            "example as `TestClass.Companion.hello()` (even if it is marked `@JvmStatic`). " +
            "To match function type parameters like `initializer` in `fun <T> lazy(initializer: () -> T)`, " +
            "use `kotlin.Function{N}` where N is the number of parameters the function takes. For example, " +
            "`kotlin.lazy(kotlin.Function0)` matches calls to `lazy { ... }`. " +
            "Function types with a receiver are also supported: a signature like " +
            "`foo(Foo.(Bar) -> Baz)` matches because the receiver is counted as the first parameter of the " +
            "function type (`kotlin.Function2`), the same as its equivalent form `foo((Foo, Bar) -> Baz)`.",
    )
    private val methods: List<ForbiddenMethod> by config(
        valuesWithReason(
            "kotlin.io.print" to "print does not allow you to configure the output stream. Use a logger instead.",
            "kotlin.io.println" to "println does not allow you to configure the output stream. Use a logger instead.",
            "java.math.BigDecimal.<init>(kotlin.Double)" to "using `BigDecimal(Double)` can result in " +
                "unexpected floating point precision behavior. Use `BigDecimal.valueOf(Double)` or " +
                "`String.toBigDecimalOrNull()` instead.",
            "java.math.BigDecimal.<init>(kotlin.String)" to "using `BigDecimal(String)` can result in a " +
                "`NumberFormatException`. Use `String.toBigDecimalOrNull()`",
            "kotlin.system.measureTimeMillis" to "It is marked as obsolete. Use `kotlin.time.measureTime` instead.",
        ),
    ) { list ->
        list.filter { it.value.isNotBlank() }.map { ForbiddenMethod(fromFunctionSignature(it.value), it.reason) }
    }

    private val assignmentLValues: MutableSet<FirElement> = Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        assignmentLValues.clear()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        val kind = functionCall.source?.kind
        if (kind !is KtRealSourceElementKind && kind !is KtFakeSourceElementKind.DesugaredIncrementOrDecrement) {
            return
        }
        val symbol = functionCall.calleeSymbol() ?: return
        checkCallableSymbol(functionCall, symbol)
    }

    override fun visitEqualityOperatorCall(equalityOperatorCall: FirEqualityOperatorCall) {
        super.visitEqualityOperatorCall(equalityOperatorCall)
        if (equalityOperatorCall.operation != FirOperation.EQ && equalityOperatorCall.operation != FirOperation.NOT_EQ) {
            return
        }
        val lhs = equalityOperatorCall.arguments.firstOrNull() ?: return
        val classId = lhs.resolvedType.classId ?: return
        val classSymbol = session.symbolProvider.getClassLikeSymbolByClassId(classId) as? FirClassSymbol<*> ?: return
        var equalsSymbol: FirNamedFunctionSymbol? = null
        with(fileContext.checkerContext) {
            classSymbol.unsubstitutedScope().processFunctionsByName(EQUALS_NAME) { candidate ->
                if (equalsSymbol == null &&
                    candidate.valueParameterSymbols.size == 1 &&
                    candidate.valueParameterSymbols.single().resolvedReturnType.isNullableAny
                ) {
                    equalsSymbol = candidate
                }
            }
        }
        equalsSymbol?.let { checkCallableSymbol(equalityOperatorCall, it) }
    }

    override fun visitCallableReferenceAccess(callableReferenceAccess: FirCallableReferenceAccess) {
        super.visitCallableReferenceAccess(callableReferenceAccess)
        val symbol = callableReferenceAccess.resolvedCallableSymbol() ?: return
        checkCallableSymbol(callableReferenceAccess, symbol)
    }

    override fun visitVariableAssignment(variableAssignment: FirVariableAssignment) {
        val _ = assignmentLValues.add(variableAssignment.lValue)
        val symbol = (variableAssignment.lValue as? FirQualifiedAccessExpression)?.resolvedCallableSymbol()
        if (symbol is FirPropertySymbol) {
            checkPropertyAccess(variableAssignment, symbol, isSetter = true)
        }
        super.visitVariableAssignment(variableAssignment)
    }

    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
        super.visitPropertyAccessExpression(propertyAccessExpression)
        if (propertyAccessExpression in assignmentLValues) return
        if (propertyAccessExpression.source?.kind !is KtRealSourceElementKind) return
        val symbol = propertyAccessExpression.resolvedCallableSymbol() as? FirPropertySymbol ?: return
        checkPropertyAccess(propertyAccessExpression, symbol, isSetter = false)
    }

    private fun checkCallableSymbol(expression: FirExpression, symbol: FirCallableSymbol<*>) {
        val candidates = collectAllSymbols(symbol)
        val matched = candidates.firstNotNullOfOrNull { candidate ->
            methods.find { it.value.match(null, candidate, session) }
        }
        if (matched != null) {
            reportForbidden(expression, matched)
        }
    }

    private fun checkPropertyAccess(expression: FirElement, symbol: FirPropertySymbol, isSetter: Boolean) {
        val candidates = collectAllSymbols(symbol).filterIsInstance<FirPropertySymbol>()
        val matched = candidates.firstNotNullOfOrNull { propSymbol ->
            val accessor: FirPropertyAccessorSymbol? = if (isSetter) propSymbol.setterSymbol else propSymbol.getterSymbol
            if (accessor != null) {
                methods.find { it.value.match(propSymbol, accessor, session) }
            } else {
                val syntheticName = syntheticAccessorName(propSymbol, isSetter) ?: return@firstNotNullOfOrNull null
                methods.find { method ->
                    when (val matcher = method.value) {
                        is FirFunctionMatcher.NameOnly -> matcher.fullyQualifiedName == syntheticName
                        is FirFunctionMatcher.WithParameters -> matcher.fullyQualifiedName == syntheticName
                    }
                }
            }
        }
        if (matched != null) {
            reportForbidden(expression, matched)
        }
    }

    private fun syntheticAccessorName(propertySymbol: FirPropertySymbol, isSetter: Boolean): String? {
        val callableId = propertySymbol.callableId ?: return null
        val propertyName = callableId.callableName.asString()
        if (propertyName.isEmpty()) return null
        val capitalized = propertyName[0].uppercaseChar() + propertyName.substring(1)
        val prefix = if (isSetter) "set" else "get"
        return callableId.copy(Name.identifier("$prefix$capitalized")).asSingleFqName().asString()
    }

    private fun collectAllSymbols(root: FirCallableSymbol<*>): List<FirCallableSymbol<*>> {
        val visited = LinkedHashSet<FirCallableSymbol<*>>()
        val queue = ArrayDeque<FirCallableSymbol<*>>()
        fun enqueue(symbol: FirCallableSymbol<*>) {
            if (visited.add(symbol)) {
                queue.addLast(symbol)
            }
        }
        enqueue(root)
        enqueue(root.unwrapFakeOverridesOrDelegated())
        with(fileContext.checkerContext) {
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val unwrapped = current.unwrapFakeOverridesOrDelegated()
                enqueue(unwrapped)
                for (overridden in current.directOverriddenSymbolsSafe()) {
                    enqueue(overridden)
                }
                if (unwrapped !== current) {
                    for (overridden in unwrapped.directOverriddenSymbolsSafe()) {
                        enqueue(overridden)
                    }
                }
            }
        }
        return visited.toList()
    }

    private fun reportForbidden(element: FirElement, forbiddenMethod: ForbiddenMethod) {
        val message = if (forbiddenMethod.reason != null) {
            "The method `${forbiddenMethod.value}` has been forbidden: ${forbiddenMethod.reason}"
        } else {
            "The method `${forbiddenMethod.value}` has been forbidden in the detekt config."
        }
        val entity = selectorEntityFor(element) ?: Entity.from(element, fileContext)
        report(Finding(entity, message))
    }

    private fun selectorEntityFor(element: FirElement): Entity? {
        if (element !is FirFunctionCall) return null
        val source = element.source ?: return null
        if (source.kind !is KtRealSourceElementKind) return null
        val selectorNode = findCallSelectorNode(source.lighterASTNode) ?: return null
        return Entity.from(selectorNode, fileContext)
    }

    private fun findCallSelectorNode(node: LighterASTNode): LighterASTNode? {
        val tree = lightTree ?: return null
        if (node.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
            node.tokenType != KtNodeTypes.SAFE_ACCESS_EXPRESSION
        ) {
            return null
        }
        return tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
    }

    internal data class ForbiddenMethod(val value: FirFunctionMatcher, val reason: String?)

    companion object {
        private val EQUALS_NAME = Name.identifier("equals")
    }
}
