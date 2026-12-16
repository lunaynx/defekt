package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.hasBody
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isMarkedNullable
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.isNullable
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.contracts.description.LogicOperationKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvable
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.expressions.impl.FirUnitExpression
import org.jetbrains.kotlin.fir.references.toResolvedPropertySymbol
import org.jetbrains.kotlin.fir.references.toResolvedValueParameterSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * This rule inspects variables marked as nullable and reports which could be
 * declared as non-nullable instead.
 *
 * It's preferred to not have functions that do "nothing".
 * A function that does nothing when the value is null hides the logic,
 * so it should not allow null values in the first place.
 * It is better to move the null checks up around the calls,
 * instead of having it inside the function.
 *
 * This could lead to less nullability overall in the codebase.
 *
 * <noncompliant>
 * class A {
 *     var a: Int? = 5
 *
 *     fun foo() {
 *         a = 6
 *     }
 * }
 *
 * class A {
 *     val a: Int?
 *         get() = 5
 * }
 *
 * fun foo() {
 *     var a: Int? = 5
 *     a = 6
 * }
 *
 * fun foo(a: Int?) {
 *     val b = a!! + 2
 * }
 *
 * fun foo(a: Int?) {
 *     if (a != null) {
 *         println(a)
 *     }
 * }
 *
 * fun foo(a: Int?) {
 *     if (a == null) return
 *     println(a)
 * }
 * </noncompliant>
 *
 * <compliant>
 * class A {
 *     var a: Int = 5
 *
 *     fun foo() {
 *         a = 6
 *     }
 * }
 *
 * class A {
 *     val a: Int
 *         get() = 5
 * }
 *
 * fun foo() {
 *     var a: Int = 5
 *     a = 6
 * }
 *
 * fun foo(a: Int) {
 *     val b = a + 2
 * }
 *
 * fun foo(a: Int) {
 *     println(a)
 * }
 * </compliant>
 */
class CanBeNonNullable(config: Config) :
    Rule(
        config,
        "Variable can be changed to non-nullable, as it is never set to null.",
    ) {

    override fun visit(root: FirFile) {
        PropertyCheckVisitor().checkFile(root)
        ParameterCheckVisitor().checkFile(root)
    }

    private inner class ParameterCheckVisitor : FirVisitorVoid() {
        private val nullableParams: MutableMap<FirValueParameterSymbol, NullableParam> = mutableMapOf()
        private val enclosingBlocks: ArrayDeque<FirBlock> = ArrayDeque()

        fun checkFile(file: FirFile) {
            file.accept(this)
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitBlock(block: FirBlock) {
            enclosingBlocks.addLast(block)
            super.visitBlock(block)
            val _ = enclosingBlocks.removeLast()
        }

        override fun visitNamedFunction(namedFunction: FirNamedFunction) {
            if (namedFunction.isOverride) return
            if (namedFunction.origin != FirDeclarationOrigin.Source ||
                namedFunction.source?.kind !is KtRealSourceElementKind
            ) {
                return
            }

            val candidateSymbols = mutableSetOf<FirValueParameterSymbol>()
            for (param in namedFunction.valueParameters) {
                val type = param.returnTypeRef.coneTypeOrNull ?: continue
                if (type.isMarkedNullable) {
                    candidateSymbols.add(param.symbol)
                    nullableParams[param.symbol] = NullableParam(param)
                }
            }

            val validSingleChildExpression = isValidSingleChildExpression(namedFunction)

            // evaluate the function body, then decide which candidate parameters can be non-nullable
            super.visitNamedFunction(namedFunction)

            candidateSymbols.asSequence()
                .mapNotNull(nullableParams::remove)
                .filter { param ->
                    val onlyNonNullCheck =
                        validSingleChildExpression && param.isNonNullChecked && !param.isNullChecked
                    param.isNonNullForced || param.isNullCheckReturnsUnit || onlyNonNullCheck
                }
                .forEach { nullableParam ->
                    report(
                        Finding(
                            Entity.from(nullableParam.param, fileContext),
                            "The nullable parameter '${nullableParam.param.name.asString()}' can be made non-nullable.",
                        ),
                    )
                }
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            val calleeName = functionCall.calleeSymbol()?.callableId?.callableName?.asString()
            if (calleeName == REQUIRE_NOT_NULL_NAME || calleeName == CHECK_NOT_NULL_NAME) {
                functionCall.argumentListExpressions().forEach { argument ->
                    updateNullableParam(argument) { it.isNonNullForced = true }
                }
            }
            checkDotAccessOnNullableExtension(functionCall)
            super.visitFunctionCall(functionCall)
        }

        override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
            checkDotAccessOnNullableExtension(propertyAccessExpression)
            super.visitPropertyAccessExpression(propertyAccessExpression)
        }

        override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
            updateNullableParam(checkNotNullCall.arguments.singleOrNull()) { it.isNonNullForced = true }
            super.visitCheckNotNullCall(checkNotNullCall)
        }

        override fun visitSafeCallExpression(safeCallExpression: FirSafeCallExpression) {
            updateNullableParam(safeCallExpression.receiver) { it.isNonNullChecked = true }
            super.visitSafeCallExpression(safeCallExpression)
        }

        override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
            getRootExpression(elvisExpression.lhs)?.let { root ->
                updateNullableParam(root) { it.isNullChecked = true }
            }
            super.visitElvisExpression(elvisExpression)
        }

        override fun visitWhenExpression(whenExpression: FirWhenExpression) {
            if (whenExpression.isIfExpression) {
                handleIfExpression(whenExpression)
            } else {
                handleWhenExpression(whenExpression)
            }
            super.visitWhenExpression(whenExpression)
        }

        private fun handleIfExpression(ifExpression: FirWhenExpression) {
            val firstBranch = ifExpression.branches.firstOrNull()
            val elseBranch = ifExpression.branches.getOrNull(1)
            val hasValidElse = isValidElseBranch(elseBranch?.result)

            evaluateCheckStatement(firstBranch?.condition, hasValidElse)

            val enclosingBlock = enclosingBlocks.lastOrNull()
            val isFirstStatement = enclosingBlock?.statements
                ?.firstOrNull { it.source?.kind is KtRealSourceElementKind } === ifExpression
            if (isFirstStatement) {
                evaluateNullCheckReturnsUnit(firstBranch?.condition, firstBranch?.result)
            }
        }

        private fun handleWhenExpression(whenExpression: FirWhenExpression) {
            val subjectInit = whenExpression.subjectVariable?.initializer
            val hasValidElse = whenExpression.branches.any {
                it.condition is FirElseIfTrueCondition && isValidElseBranch(it.result)
            }
            if (subjectInit != null) {
                val subjectParams = collectNullableVariableSymbols(subjectInit)
                if (subjectParams.isNotEmpty()) {
                    evaluateSubjectWhenExpression(whenExpression, subjectParams, hasValidElse)
                }
            } else {
                for (branch in whenExpression.branches) {
                    if (branch.condition is FirElseIfTrueCondition) continue
                    evaluateCheckStatement(branch.condition, hasValidElse)
                }
            }
        }

        private fun checkDotAccessOnNullableExtension(access: FirQualifiedAccessExpression) {
            if (access.source?.kind !is KtRealSourceElementKind) return
            if (access is FirFunctionCall && access.origin != FirFunctionCallOrigin.Regular) return
            val explicitReceiver = access.explicitReceiver ?: return
            if (explicitReceiver is FirCheckedSafeCallSubject) return
            val receiverType = access.resolvedCallableSymbol()?.resolvedReceiverType ?: return
            if (receiverType.isMarkedNullable) {
                getRootExpression(explicitReceiver)?.let { root ->
                    updateNullableParam(root) { it.isNullChecked = true }
                }
            }
        }

        private fun isValidSingleChildExpression(function: FirNamedFunction): Boolean {
            val body = function.body ?: return false
            val bodySource = body.source ?: return false
            if (bodySource.kind !is KtRealSourceElementKind || bodySource.elementType != KtNodeTypes.BLOCK) {
                return false
            }
            val realStatements = body.statements.filter { it.source?.kind is KtRealSourceElementKind }
            val single = realStatements.singleOrNull() ?: return false
            return when (single) {
                is FirReturnExpression -> false

                is FirWhenExpression -> single.branches.none { it.condition is FirElseIfTrueCondition }

                is FirSafeCallExpression -> true

                is FirQualifiedAccessExpression -> false

                else -> true
            }
        }

        private fun evaluateNullCheckReturnsUnit(condition: FirExpression?, thenResult: FirBlock?) {
            val firstThenStmt = thenResult?.statements
                ?.firstOrNull { it.source?.kind is KtRealSourceElementKind }
                ?: return
            if (firstThenStmt !is FirReturnExpression) return
            if (firstThenStmt.result !is FirUnitExpression ||
                firstThenStmt.result.source?.kind is KtRealSourceElementKind
            ) {
                return
            }

            if (condition is FirEqualityOperatorCall && isNullEquality(condition)) {
                nullComparedParamSymbol(condition)?.let { nullableParams[it] }?.let {
                    it.isNullCheckReturnsUnit = true
                }
            }
        }

        private fun evaluateCheckStatement(condition: FirExpression?, hasValidElse: Boolean) {
            val nonNullChecks = getNonNullChecks(condition, parentIsOr = false)
            if (nonNullChecks.isEmpty()) return
            for (symbol in nonNullChecks) {
                val nullableParam = nullableParams[symbol] ?: continue
                nullableParam.isNonNullChecked = true
                if (hasValidElse) {
                    nullableParam.isNullChecked = true
                }
            }
        }

        private fun getNonNullChecks(
            expression: FirExpression?,
            parentIsOr: Boolean,
        ): List<FirValueParameterSymbol> =
            when (val unwrapped = unwrapSmartCast(expression)) {
                is FirBooleanOperatorExpression -> {
                    val isOr = unwrapped.kind == LogicOperationKind.OR
                    val results = mutableListOf<FirValueParameterSymbol>()
                    results.addAll(getNonNullChecks(unwrapped.leftOperand, parentIsOr = isOr))
                    results.addAll(getNonNullChecks(unwrapped.rightOperand, parentIsOr = isOr))
                    results
                }

                is FirEqualityOperatorCall -> {
                    if (isNullEquality(unwrapped)) {
                        nullComparedParamSymbol(unwrapped)?.let { nullableParams[it] }?.let {
                            it.isNullChecked = true
                        }
                        emptyList()
                    } else if (isNonNullEquality(unwrapped) && !parentIsOr) {
                        listOfNotNull(nullComparedParamSymbol(unwrapped))
                    } else {
                        emptyList()
                    }
                }

                is FirTypeOperatorCall -> evaluateTypeOperatorCall(unwrapped)

                else -> emptyList()
            }

        private fun evaluateTypeOperatorCall(call: FirTypeOperatorCall): List<FirValueParameterSymbol> {
            if (call.operation != FirOperation.IS && call.operation != FirOperation.NOT_IS) {
                return emptyList()
            }
            val symbol = extractParamSymbol(call.arguments.singleOrNull()) ?: return emptyList()
            val isNegated = call.operation == FirOperation.NOT_IS
            val typeMarkedNullable = call.conversionTypeRef.coneTypeOrNull?.isMarkedNullable == true
            val isNullableCheck = (typeMarkedNullable && !isNegated) || (!typeMarkedNullable && isNegated)
            return if (isNullableCheck) {
                nullableParams[symbol]?.let { it.isNullChecked = true }
                emptyList()
            } else {
                listOf(symbol)
            }
        }

        private fun evaluateSubjectWhenExpression(
            whenExpression: FirWhenExpression,
            subjectSymbols: List<FirValueParameterSymbol>,
            hasValidElse: Boolean,
        ) {
            var isNonNullChecked = false
            var isNullChecked = false

            fun inspectCondition(condition: FirExpression) {
                when (val unwrapped = unwrapSmartCast(condition)) {
                    is FirBooleanOperatorExpression -> {
                        inspectCondition(unwrapped.leftOperand)
                        inspectCondition(unwrapped.rightOperand)
                    }

                    is FirEqualityOperatorCall -> {
                        if (isNullEquality(unwrapped)) {
                            isNullChecked = true
                        }
                    }

                    is FirTypeOperatorCall -> {
                        if (unwrapped.operation == FirOperation.IS || unwrapped.operation == FirOperation.NOT_IS) {
                            val isNegated = unwrapped.operation == FirOperation.NOT_IS
                            val typeMarkedNullable =
                                unwrapped.conversionTypeRef.coneTypeOrNull?.isMarkedNullable == true
                            if ((typeMarkedNullable && !isNegated) || (!typeMarkedNullable && isNegated)) {
                                isNullChecked = true
                            } else {
                                isNonNullChecked = true
                            }
                        }
                    }
                }
            }

            for (branch in whenExpression.branches) {
                if (branch.condition is FirElseIfTrueCondition) continue
                inspectCondition(branch.condition)
            }

            if (hasValidElse) {
                if (isNullChecked) {
                    isNonNullChecked = true
                } else if (isNonNullChecked) {
                    isNullChecked = true
                }
            }

            for (symbol in subjectSymbols) {
                nullableParams[symbol]?.let { param ->
                    if (isNullChecked) param.isNullChecked = true
                    if (isNonNullChecked) param.isNonNullChecked = true
                }
            }
        }

        private fun collectNullableVariableSymbols(expression: FirExpression): List<FirValueParameterSymbol> {
            val result = mutableListOf<FirValueParameterSymbol>()
            expression.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        element.acceptChildren(this)
                    }

                    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                        val symbol = propertyAccessExpression.calleeReference.toResolvedValueParameterSymbol()
                        if (symbol != null && symbol.resolvedReturnType.isMarkedNullable) {
                            result.add(symbol)
                        }
                        super.visitPropertyAccessExpression(propertyAccessExpression)
                    }
                },
            )
            return result
        }

        private fun isValidElseBranch(elseBlock: FirBlock?): Boolean {
            if (elseBlock == null) return false
            if (elseBlock.source?.elementType == KtNodeTypes.BLOCK) return true
            val single = elseBlock.statements.singleOrNull()
            return single !is FirWhenExpression
        }

        private fun isNullEquality(call: FirEqualityOperatorCall): Boolean =
            (call.operation == FirOperation.EQ || call.operation == FirOperation.IDENTITY) &&
                call.arguments.any { it.isNullLiteral }

        private fun isNonNullEquality(call: FirEqualityOperatorCall): Boolean =
            (call.operation == FirOperation.NOT_EQ || call.operation == FirOperation.NOT_IDENTITY) &&
                call.arguments.any { it.isNullLiteral }

        private fun nullComparedParamSymbol(call: FirEqualityOperatorCall): FirValueParameterSymbol? {
            val args = call.arguments
            if (args.size != 2) return null
            val nonNullSide = when {
                args[0].isNullLiteral -> args[1]
                args[1].isNullLiteral -> args[0]
                else -> return null
            }
            return extractParamSymbol(nonNullSide)
        }

        private fun getRootExpression(expression: FirExpression?): FirExpression? {
            var current = unwrapSmartCast(expression)
            while (current != null) {
                current = when (current) {
                    is FirSafeCallExpression -> unwrapSmartCast(current.receiver)

                    is FirQualifiedAccessExpression -> {
                        val explicit = current.explicitReceiver ?: return current
                        unwrapSmartCast(explicit)
                    }

                    else -> return current
                }
            }
            return null
        }

        private fun extractParamSymbol(expression: FirExpression?): FirValueParameterSymbol? {
            val unwrapped = unwrapSmartCast(expression) as? FirPropertyAccessExpression ?: return null
            if (unwrapped.explicitReceiver != null) return null
            return unwrapped.calleeReference.toResolvedValueParameterSymbol()
        }

        private fun updateNullableParam(expression: FirExpression?, update: (NullableParam) -> Unit) {
            val symbol = extractParamSymbol(expression) ?: return
            nullableParams[symbol]?.let(update)
        }

        private fun unwrapSmartCast(expression: FirExpression?): FirExpression? {
            var current = expression
            while (current is FirSmartCastExpression) {
                current = current.originalExpression
            }
            return current
        }
    }

    private class NullableParam(val param: FirValueParameter) {
        var isNullChecked = false
        var isNonNullChecked = false
        var isNonNullForced = false
        var isNullCheckReturnsUnit = false
    }

    private inner class PropertyCheckVisitor : FirVisitorVoid() {
        private val candidateProps: LinkedHashMap<FirPropertySymbol, FirProperty> = linkedMapOf()
        private val enclosingClasses: ArrayDeque<FirClass> = ArrayDeque()

        fun checkFile(file: FirFile) {
            collectCandidateProps(file)
            file.accept(this)
            candidateProps.values.forEach { property ->
                report(
                    Finding(
                        Entity.from(property, fileContext),
                        "The nullable variable '${property.name.asString()}' can be made non-nullable.",
                    ),
                )
            }
        }

        private fun collectCandidateProps(file: FirFile) {
            file.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        element.acceptChildren(this)
                    }

                    override fun visitClass(klass: FirClass) {
                        enclosingClasses.addLast(klass)
                        super.visitClass(klass)
                        val _ = enclosingClasses.removeLast()
                    }

                    override fun visitProperty(property: FirProperty) {
                        if (property.isCandidate()) {
                            candidateProps[property.symbol] = property
                        }
                        super.visitProperty(property)
                    }
                },
            )
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitVariableAssignment(variableAssignment: FirVariableAssignment) {
            val assignedSymbol = (variableAssignment.lValue as? FirResolvable)
                ?.calleeReference
                ?.toResolvedPropertySymbol()
            if (assignedSymbol != null &&
                assignedSymbol in candidateProps &&
                variableAssignment.rValue.isNullableExpression()
            ) {
                val _ = candidateProps.remove(assignedSymbol)
            }
            super.visitVariableAssignment(variableAssignment)
        }

        private fun FirProperty.isExcludedMember(): Boolean =
            isOpen || isAbstract || enclosingClasses.lastOrNull()?.isInterface == true

        private fun FirProperty.isCandidate(): Boolean {
            if (origin != FirDeclarationOrigin.Source) return false
            val propSource = source ?: return false
            if (propSource.kind !is KtRealSourceElementKind || propSource.elementType != KtNodeTypes.PROPERTY) {
                return false
            }
            if (!isLocal && isExcludedMember()) return false

            val returnTypeSource = returnTypeRef.source ?: return false
            if (returnTypeSource.kind !is KtRealSourceElementKind) return false
            val declaredType = returnTypeRef.coneTypeOrNull ?: return false
            if (!declaredType.isMarkedNullable) return false

            val customGetter = getter?.takeIf {
                it.origin == FirDeclarationOrigin.Source &&
                    it.source?.kind is KtRealSourceElementKind &&
                    it.hasBody
            }

            val isSetToNonNullable = initializer?.isNullableExpression() != true &&
                customGetter?.returnsNullable() != true &&
                (delegate == null || !delegateReturnsNullable())

            val cannotSetViaNonPrivateMeans =
                isLocal || !isVar || isPrivate || setter?.isPrivate == true

            return isSetToNonNullable && cannotSetViaNonPrivateMeans
        }

        private fun FirProperty.delegateReturnsNullable(): Boolean {
            val getterBody = getter?.body ?: return true
            val getValueCall = findGetValueCall(getterBody) ?: return true
            val functionSymbol = getValueCall.calleeSymbol() ?: return true
            val returnType = functionSymbol.resolvedReturnType
            return if (returnType is ConeTypeParameterType) {
                returnType.isNullable(session)
            } else {
                returnType.isMarkedNullable
            }
        }

        private fun findGetValueCall(block: FirBlock): FirFunctionCall? {
            var found: FirFunctionCall? = null
            block.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        if (found == null) {
                            element.acceptChildren(this)
                        }
                    }

                    override fun visitFunctionCall(functionCall: FirFunctionCall) {
                        if (found == null && functionCall.calleeReference.name.asString() == "getValue") {
                            found = functionCall
                        } else {
                            super.visitFunctionCall(functionCall)
                        }
                    }
                },
            )
            return found
        }

        private fun FirPropertyAccessor.returnsNullable(): Boolean {
            val accessorBody = body ?: return true
            var hasNullableReturn = false
            accessorBody.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        if (!hasNullableReturn) {
                            element.acceptChildren(this)
                        }
                    }

                    override fun visitReturnExpression(returnExpression: FirReturnExpression) {
                        if (returnExpression.target.labeledElement === this@returnsNullable) {
                            if (returnExpression.result.isNullableExpression()) {
                                hasNullableReturn = true
                            }
                        }
                        super.visitReturnExpression(returnExpression)
                    }
                },
            )
            return hasNullableReturn
        }

        private fun FirExpression.isNullableExpression(): Boolean {
            if (this is FirSafeCallExpression) {
                return receiver.isNullableExpression() ||
                    (selector as? FirExpression)?.isNullableExpression() == true
            }
            val type = resolvedType
            // only consider explicitly nullable type parameters as nullable so `val x: T? = t` is still flagged
            return if (type is ConeTypeParameterType) {
                type.isMarkedNullable
            } else {
                type.isNullable(session)
            }
        }
    }

    private companion object {
        private const val REQUIRE_NOT_NULL_NAME = "requireNotNull"
        private const val CHECK_NOT_NULL_NAME = "checkNotNull"
    }
}
