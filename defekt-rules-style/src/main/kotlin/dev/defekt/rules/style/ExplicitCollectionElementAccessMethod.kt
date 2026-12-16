package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isMap
import dev.defekt.fir.utils.isUnit
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.utils.isOperator
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId

/**
 * In Kotlin functions `get` or `set` can be replaced with the shorter operator — `[]`,
 * see [Indexed access operator](https://kotlinlang.org/docs/operator-overloading.html#indexed-access-operator).
 * Prefer the usage of the indexed access operator `[]` for map or list element access or insert methods.
 *
 * <noncompliant>
 * val map = mutableMapOf<String, String>()
 * map.put("key", "value")
 * val value = map.get("key")
 * </noncompliant>
 *
 * <compliant>
 * val map = mutableMapOf<String, String>()
 * map["key"] = "value"
 * val value = map["key"]
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class ExplicitCollectionElementAccessMethod(config: Config) :
    Rule(
        config,
        "Prefer usage of the indexed access operator [] for map element access or insert methods.",
    ) {

    private val parents: ArrayDeque<FirElement> = ArrayDeque()

    override fun preVisit(root: FirFile) {
        parents.clear()
    }

    override fun visitElement(element: FirElement) {
        parents.addLast(element)
        element.acceptChildren(this)
        val _ = parents.removeLast()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        checkFunctionCall(functionCall)
        parents.addLast(functionCall)
        functionCall.acceptChildren(this)
        val _ = parents.removeLast()
    }

    private fun checkFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.origin != FirFunctionCallOrigin.Regular) return
        val source = functionCall.source ?: return
        if (source.kind !is KtRealSourceElementKind) return
        if (functionCall.explicitReceiver == null || functionCall.explicitReceiver is FirCheckedSafeCallSubject) return

        val tree = lightTree ?: return
        val sourceNode = source.lighterASTNode
        val (dotQualifiedNode, callNode) = when (sourceNode.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION -> {
                val selector = tree.children(sourceNode)
                    .lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
                    ?: return
                sourceNode to selector
            }

            KtNodeTypes.CALL_EXPRESSION -> {
                val parent = tree.parent(sourceNode)?.takeIf {
                    it.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION
                } ?: return
                parent to sourceNode
            }

            else -> return
        }

        val valueArgs = valueArgumentNodes(callNode)
        if (isIndexGetterRecommended(functionCall, valueArgs) || isIndexSetterRecommended(functionCall, valueArgs)) {
            report(Finding(Entity.from(dotQualifiedNode, fileContext), description))
        }
    }

    private fun valueArgumentNodes(callNode: LighterASTNode): List<LighterASTNode> {
        val tree = lightTree ?: return emptyList()
        val argList = tree.firstChildOfType(callNode, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return emptyList()
        return tree.childrenOfType(argList, KtNodeTypes.VALUE_ARGUMENT)
    }

    private fun isIndexGetterRecommended(
        functionCall: FirFunctionCall,
        valueArgs: List<LighterASTNode>,
    ): Boolean {
        if (functionCall.calleeReference.name.asString() != "get") return false
        val tree = lightTree ?: return false
        val getter = functionCall.calleeSymbol() as? FirNamedFunctionSymbol ?: return false
        return valueArgs.none { tree.firstChildOfType(it, KtTokens.MUL) != null } &&
            valueArgs.isNotEmpty() && // getter must have a minimum of one key
            canReplace(valueArgs.size, getter) &&
            shouldReplace(getter)
    }

    private fun isIndexSetterRecommended(
        functionCall: FirFunctionCall,
        valueArgs: List<LighterASTNode>,
    ): Boolean {
        val recommended = when (functionCall.calleeReference.name.asString()) {
            "set" -> {
                val setter = functionCall.calleeSymbol() as? FirNamedFunctionSymbol
                setter != null &&
                    valueArgs.size >= 2 && // setter must have a minimum of one key and a value
                    canReplace(valueArgs.size, setter) &&
                    shouldReplace(setter)
            }

            // `put` is not an operator function, but can be replaced with indexer when the caller is Map
            "put" -> isCallerMap(functionCall, valueArgs.size)

            else -> false
        }
        return recommended && unusedReturnValue(functionCall)
    }

    private fun canReplace(argCount: Int, function: FirNamedFunctionSymbol): Boolean {
        if (!function.isOperator) return false
        if (argCount !in function.expectedArgumentsRange()) return false

        // can't use index operator when insufficient information is available to infer type variable
        val paramTypeNames = function.valueParameterSymbols.mapNotNull { param ->
            (param.resolvedReturnType as? ConeTypeParameterType)?.lookupTag?.name?.asString()
        }.toSet()
        val typeParameterNames = function.typeParameterSymbols.map { it.name.asString() }
        return paramTypeNames.containsAll(typeParameterNames)
    }

    private fun FirNamedFunctionSymbol.expectedArgumentsRange(): IntRange {
        val required = valueParameterSymbols.count { !it.isVararg && !it.hasDefaultValue }
        val max = if (valueParameterSymbols.any { it.isVararg }) Int.MAX_VALUE else valueParameterSymbols.size
        return required..max
    }

    private fun shouldReplace(function: FirNamedFunctionSymbol): Boolean {
        val isJava = function.origin is FirDeclarationOrigin.Java ||
            function.origin == FirDeclarationOrigin.Enhancement
        if (!isJava) return true

        // only recommend known Java collection types for get/set index replacement
        val javaClass = function.callableId.classId ?: return false
        return javaClass in ALLOWED_JAVA_COLLECTION_CLASSES
    }

    private fun isCallerMap(functionCall: FirFunctionCall, argCount: Int): Boolean {
        if (argCount != 2) return false
        val symbol = functionCall.calleeSymbol() as? FirNamedFunctionSymbol ?: return false
        if (symbol.callableId.classId == null) return false
        val receiverType = functionCall.dispatchReceiver?.resolvedType ?: return false
        return receiverType.isMap(session)
    }

    private fun unusedReturnValue(functionCall: FirFunctionCall): Boolean {
        val parent = parents.lastOrNull() ?: return false
        if (parent is FirBlock) {
            val grandParent = parents.getOrNull(parents.size - 2)
            if (grandParent is FirAnonymousFunction &&
                parent.statements.lastOrNull { it.source?.kind is KtRealSourceElementKind } === functionCall
            ) {
                return grandParent.returnTypeRef.coneTypeOrNull?.isUnit(session) == true
            }
            return true
        }
        if (parent is FirReturnExpression && parent.source?.kind !is KtRealSourceElementKind) {
            val lambda = parent.target.labeledElement as? FirAnonymousFunction ?: return false
            return lambda.returnTypeRef.coneTypeOrNull?.isUnit(session) == true
        }
        return false
    }

    private companion object {
        val ALLOWED_JAVA_COLLECTION_CLASSES: Set<ClassId> = setOf(
            ClassId.fromString("java/util/ArrayList"),
            ClassId.fromString("java/util/HashMap"),
            ClassId.fromString("java/util/LinkedHashMap"),
        )
    }
}
