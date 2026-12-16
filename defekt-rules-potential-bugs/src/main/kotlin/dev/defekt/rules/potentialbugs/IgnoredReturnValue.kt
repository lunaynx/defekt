package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.containingClassLookupTag
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirArgumentList
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirComparisonExpression
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirSpreadArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedExpression
import org.jetbrains.kotlin.fir.java.declarations.FirJavaClass
import org.jetbrains.kotlin.fir.java.javaAnnotationProvider
import org.jetbrains.kotlin.fir.resolve.toClassSymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.load.java.structure.JavaAnnotation
import org.jetbrains.kotlin.load.java.structure.JavaPackage
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.lang.reflect.Method

/**
 * This rule warns on instances where a function, annotated with either `@CheckReturnValue` or `@CheckResult`,
 * returns a value but that value is not used in any way. The Kotlin compiler gives no warning for this scenario
 * normally so that's the rationale behind this rule.
 *
 * fun returnsValue() = 42
 * fun returnsNoValue() {}
 *
 * <noncompliant>
 * returnsValue()
 * </noncompliant>
 *
 * <compliant>
 * if (42 == returnsValue()) {}
 * val x = returnsValue()
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class IgnoredReturnValue(config: Config) :
    Rule(
        config,
        "This call returns a value which is ignored",
    ) {

    @Configuration("If the rule should check only methods matching to configuration, or all methods")
    private val restrictToConfig: Boolean by config(defaultValue = true)

    @Configuration(
        "List of simple glob patterns for annotation names that require return values to be used. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns)."
    )
    private val returnValueAnnotations: List<Regex> by config(
        listOf(
            "CheckResult",
            "*.CheckResult",
            "CheckReturnValue",
            "*.CheckReturnValue",
        )
    ) {
        it.map(String::pathGlobToRegex)
    }

    @Configuration(
        "List of simple glob patterns for annotation names that skip this inspection. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns)."
    )
    private val ignoreReturnValueAnnotations: List<Regex> by config(
        listOf(
            "CanIgnoreReturnValue",
            "*.CanIgnoreReturnValue",
        )
    ) {
        it.map(String::pathGlobToRegex)
    }

    @Configuration(
        "List of simple glob patterns for return type names that should not be ignored. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns)."
    )
    private val returnValueTypes: List<Regex> by config(
        listOf(
            "kotlin.Function*",
            "kotlin.sequences.Sequence",
            "kotlinx.coroutines.flow.*Flow",
            "java.util.stream.*Stream",
        ),
    ) { it.map(String::pathGlobToRegex) }

    @Configuration(
        "List of function signatures which should be ignored by this rule. " +
            "Specifying fully-qualified function signature with name only (i.e. `java.time.LocalDate.now`) will " +
            "ignore all function calls matching the name. Specifying fully-qualified function signature with " +
            "parameters (i.e. `java.time.LocalDate.now(java.time.Clock)`) will ignore only function calls matching " +
            "the name and parameters exactly."
    )
    private val ignoreFunctionCall: List<FirFunctionMatcher> by config(emptyList<String>()) {
        it.map(FirFunctionMatcher::fromFunctionSignature)
    }

    private val ancestorStack: ArrayDeque<FirElement> = ArrayDeque()

    override fun preVisit(root: FirFile) {
        ancestorStack.clear()
    }

    override fun visitElement(element: FirElement) {
        ancestorStack.addLast(element)
        try {
            super.visitElement(element)
        } finally {
            val _ = ancestorStack.removeLast()
        }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        checkFunctionCall(functionCall)
        super.visitFunctionCall(functionCall)
    }

    private fun checkFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.source?.kind != KtRealSourceElementKind) return

        val symbol = functionCall.calleeSymbol() ?: return
        val returnType = functionCall.resolvedType
        if (returnType.classId == StandardClassIds.Unit || returnType.classId == StandardClassIds.Nothing) return

        if (ignoreFunctionCall.any { it.match(symbol, session) }) return

        if (isExpressionUsed(functionCall, ancestorStack.lastIndex)) return

        val containingClass = symbol.containingClassLookupTag()?.toClassSymbol(session)
        val annotations = buildList {
            for (annotation in symbol.resolvedAnnotationsWithClassIds) {
                annotation.toAnnotationClassIdSafe(session)?.let(::add)
            }
            if (containingClass != null) {
                for (annotation in containingClass.resolvedAnnotationsWithClassIds) {
                    annotation.toAnnotationClassIdSafe(session)?.let(::add)
                }
                addAll(javaPackageAnnotations(containingClass))
            }
        }

        if (annotations.any { it in ignoreReturnValueAnnotations }) return

        if (restrictToConfig &&
            returnType !in returnValueTypes &&
            annotations.none { it in returnValueAnnotations }
        ) {
            return
        }

        val entity = callExpressionEntity(functionCall)
        val calleeText = functionCall.calleeReference.source?.let { fileContext.signatureOf(it) }
            ?: functionCall.calleeReference.name.asString()
        report(
            Finding(
                entity = entity,
                message = "The call $calleeText is returning a value that is ignored.",
            )
        )
    }

    private fun callExpressionEntity(functionCall: FirFunctionCall): Entity {
        val calleeSource = functionCall.calleeReference.source
        val tree = lightTree
        if (calleeSource != null && tree != null) {
            var current = tree.parent(calleeSource.lighterASTNode)
            while (current != null) {
                if (current.tokenType == KtNodeTypes.CALL_EXPRESSION) {
                    return Entity.from(current, fileContext)
                }
                if (current.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                    current.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
                ) {
                    break
                }
                current = tree.parent(current)
            }
            return Entity.from(calleeSource, fileContext)
        }
        return Entity.from(functionCall, fileContext)
    }

    private fun isExpressionUsed(expression: FirExpression, parentIndex: Int): Boolean {
        if (parentIndex < 0) return false
        val parent = ancestorStack[parentIndex]
        return when (parent) {
            is FirBlock -> {
                val statements = parent.statements
                if (statements.isEmpty() || statements.last() !== expression) {
                    false
                } else {
                    isBlockValueUsed(parent, parentIndex - 1)
                }
            }

            is FirReturnExpression -> isReturnValueUsed(parent)

            is FirWhenBranch -> {
                if (parent.condition === expression) {
                    true
                } else {
                    val whenIndex = parentIndex - 1
                    val whenExpr = ancestorStack.getOrNull(whenIndex) as? FirWhenExpression ?: return false
                    isExpressionUsed(whenExpr, whenIndex - 1)
                }
            }

            is FirWhenExpression -> parent.subjectVariable?.initializer === expression

            is FirLoop -> parent.condition === expression

            is FirVariableAssignment -> parent.rValue === expression || parent.lValue === expression

            is FirThrowExpression -> parent.exception === expression

            is FirWrappedExpression,
            is FirSmartCastExpression,
            is FirArgumentList,
            is FirNamedArgumentExpression,
            is FirSpreadArgumentExpression,
            is FirCollectionLiteral,
            is FirVarargArgumentsExpression,
            is FirQualifiedAccessExpression,
            is FirEqualityOperatorCall,
            is FirComparisonExpression,
            is FirTypeOperatorCall,
            is FirCheckNotNullCall,
            is FirSafeCallExpression,
            is FirElvisExpression,
            is FirBooleanOperatorExpression,
            is FirStringConcatenationCall -> true

            is FirVariable ->
                parent.initializer === expression || parent.delegate === expression

            else -> false
        }
    }

    private fun isBlockValueUsed(block: FirBlock, blockParentIndex: Int): Boolean {
        if (blockParentIndex < 0) return false
        val blockParent = ancestorStack[blockParentIndex]
        return when (blockParent) {
            is FirWhenBranch -> {
                val whenIndex = blockParentIndex - 1
                val whenExpr = ancestorStack.getOrNull(whenIndex) as? FirWhenExpression ?: return false
                isExpressionUsed(whenExpr, whenIndex - 1)
            }

            is FirTryExpression -> {
                if (blockParent.finallyBlock === block) {
                    false
                } else {
                    isExpressionUsed(blockParent, blockParentIndex - 1)
                }
            }

            is FirCatch -> {
                val tryIndex = blockParentIndex - 1
                val tryExpr = ancestorStack.getOrNull(tryIndex) as? FirTryExpression ?: return false
                isExpressionUsed(tryExpr, tryIndex - 1)
            }

            is FirBlock -> {
                val statements = blockParent.statements
                statements.isNotEmpty() && statements.last() === block &&
                    isBlockValueUsed(blockParent, blockParentIndex - 1)
            }

            is FirAnonymousFunction,
            is FirFunction,
            is FirPropertyAccessor,
            is FirConstructor,
            is FirAnonymousInitializer,
            is FirLoop -> false

            else -> false
        }
    }

    private fun isReturnValueUsed(returnExpression: FirReturnExpression): Boolean {
        val target = returnExpression.target.labeledElement
        if (target !is FirAnonymousFunction) return true

        val lambdaIndex = ancestorStack.indexOfLast { it is FirAnonymousFunctionExpression && it.anonymousFunction === target }
        if (lambdaIndex < 0) return true

        val enclosingCallIndex = findEnclosingCallForLambdaArgument(lambdaIndex) ?: return true
        val parentCall = ancestorStack[enclosingCallIndex] as? FirFunctionCall ?: return true
        val parentCallableId = parentCall.calleeSymbol()?.callableId
        if (parentCallableId in lambdaResultScopeFunctions) {
            return isExpressionUsed(parentCall, enclosingCallIndex - 1)
        }
        return true
    }

    private fun findEnclosingCallForLambdaArgument(lambdaIndex: Int): Int? {
        var index = lambdaIndex - 1
        while (index >= 0) {
            when (ancestorStack[index]) {
                is FirWrappedExpression,
                is FirArgumentList -> index--
                is FirFunctionCall -> return index
                else -> return null
            }
        }
        return null
    }

    // inspects FirJavaClass to retrieve package-info.java annotations not exposed on FirClassSymbol
    @OptIn(SymbolInternals::class)
    private fun javaPackageAnnotations(classSymbol: FirClassSymbol<*>): List<ClassId> {
        val javaClass = classSymbol.fir as? FirJavaClass ?: return emptyList()
        val javaPackage = getJavaPackageMethod?.let { method ->
            runCatching { method.invoke(javaClass) as? JavaPackage }.getOrNull()
        } ?: return emptyList()

        val rawAnnotations = buildList<JavaAnnotation> {
            addAll(javaPackage.annotations)
            runCatching { session.javaAnnotationProvider?.getPackageAnnotations(javaPackage) }
                .getOrNull()
                ?.let(::addAll)
        }
        return rawAnnotations.mapNotNull { it.classId }.distinct()
    }

    private operator fun List<Regex>.contains(type: ConeKotlinType?): Boolean = contains(type?.classId)

    private operator fun List<Regex>.contains(classId: ClassId?): Boolean {
        val name = classId?.asSingleFqName()?.asString() ?: return false
        return any { it.matches(name) }
    }

    companion object {
        private val lambdaResultScopeFunctions = listOf("with", "run", "let").map {
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier(it))
        }.toSet()

        private val getJavaPackageMethod: Method? = runCatching {
            FirJavaClass::class.java.getMethod("getJavaPackage\$org_jetbrains_kotlin_fir_jvm")
        }.getOrNull()
    }
}
