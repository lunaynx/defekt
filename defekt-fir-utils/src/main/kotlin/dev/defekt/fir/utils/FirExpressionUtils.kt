package dev.defekt.fir.utils

import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.contracts.description.LogicOperationKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirAnonymousObjectExpression
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirComparisonExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.types.ConstantValueKind

private val NUMERIC_LITERAL_KINDS: Set<ConstantValueKind> = setOf(
    ConstantValueKind.Byte,
    ConstantValueKind.Short,
    ConstantValueKind.Int,
    ConstantValueKind.Long,
    ConstantValueKind.UnsignedByte,
    ConstantValueKind.UnsignedShort,
    ConstantValueKind.UnsignedInt,
    ConstantValueKind.UnsignedLong,
    ConstantValueKind.IntegerLiteral,
    ConstantValueKind.UnsignedIntegerLiteral,
    ConstantValueKind.Float,
    ConstantValueKind.Double,
)

/**
 * Returns `true` if this element is a numeric literal expression (`Int`, `Long`, `Float`, `Double`, etc.).
 */
val FirElement.isNumericLiteral: Boolean
    get() = this is FirLiteralExpression && kind in NUMERIC_LITERAL_KINDS

/**
 * Returns `true` if this element is a boolean literal (`true` or `false`).
 */
val FirElement.isBooleanLiteral: Boolean
    get() = this is FirLiteralExpression && kind == ConstantValueKind.Boolean

/**
 * Returns `true` if this element is the `null` literal.
 */
val FirElement.isNullLiteral: Boolean
    get() = this is FirLiteralExpression && kind == ConstantValueKind.Null

/**
 * Returns `true` if this element is a string literal expression.
 */
val FirElement.isStringLiteral: Boolean
    get() = this is FirLiteralExpression && kind == ConstantValueKind.String

/**
 * Returns `true` if this element is a character literal expression.
 */
val FirElement.isCharLiteral: Boolean
    get() = this is FirLiteralExpression && kind == ConstantValueKind.Char

/**
 * Returns the literal value if this element is a [FirLiteralExpression], or `null` otherwise.
 */
val FirElement.literalValueOrNull: Any?
    get() = (this as? FirLiteralExpression)?.value

/**
 * Returns `true` if this element is a string template (`FirStringConcatenationCall`).
 */
val FirElement.isStringTemplate: Boolean
    get() = this is FirStringConcatenationCall

/**
 * Returns the constituent expressions of a [FirStringConcatenationCall] string template.
 */
val FirStringConcatenationCall.stringTemplateEntries: List<FirExpression>
    get() = argumentList.arguments

/**
 * Returns `true` if this element is a safe-call expression (`?.`).
 */
val FirElement.isSafeCall: Boolean
    get() = this is FirSafeCallExpression

/**
 * Returns `true` if this element is a not-null assertion expression (`!!`).
 */
val FirElement.isNotNullAssertion: Boolean
    get() = this is FirCheckNotNullCall

/**
 * Returns `true` if this element is an Elvis expression (`?:`).
 */
val FirElement.isElvis: Boolean
    get() = this is FirElvisExpression

/**
 * Returns `true` if this element is a short-circuit boolean operator (`&&` or `||`).
 */
val FirElement.isLogicalOperator: Boolean
    get() = this is FirBooleanOperatorExpression

/**
 * Returns `true` if this element is a logical AND (`&&`) expression.
 */
val FirElement.isLogicalAnd: Boolean
    get() = this is FirBooleanOperatorExpression && kind == LogicOperationKind.AND

/**
 * Returns `true` if this element is a logical OR (`||`) expression.
 */
val FirElement.isLogicalOr: Boolean
    get() = this is FirBooleanOperatorExpression && kind == LogicOperationKind.OR

/**
 * Returns `true` if this element is an equality operator (`==`, `!=`, `===`, `!==`).
 */
val FirElement.isEqualityOperator: Boolean
    get() = this is FirEqualityOperatorCall

/**
 * Returns `true` if this element is a referential equality operator (`===` or `!==`).
 */
val FirElement.isReferentialEquality: Boolean
    get() = this is FirEqualityOperatorCall &&
        (operation == FirOperation.IDENTITY || operation == FirOperation.NOT_IDENTITY)

/**
 * Returns `true` if this element is an ordering comparison (`<`, `<=`, `>`, `>=`).
 */
val FirElement.isComparisonOperator: Boolean
    get() = this is FirComparisonExpression

/**
 * Returns `true` if this [FirWhenExpression] was lowered from an `if` / `else if` expression.
 */
val FirWhenExpression.isIfExpression: Boolean
    get() = source?.elementType == KtNodeTypes.IF

/**
 * Returns `true` if this [FirWhenExpression] originated from a `when` expression (not an `if`).
 */
val FirWhenExpression.isWhenExpression: Boolean
    get() = !isIfExpression

/**
 * Returns `true` if this [FirLoop] was lowered from a `for` loop.
 */
val FirLoop.isForLoop: Boolean
    get() = this is FirWhileLoop && source?.elementType == KtNodeTypes.FOR

/**
 * Returns `true` if this [FirLoop] originated from a `while` loop (not a `for` loop).
 */
val FirLoop.isWhileLoop: Boolean
    get() = this is FirWhileLoop && source?.elementType != KtNodeTypes.FOR

/**
 * Returns `true` if this [FirLoop] is a `do { ... } while (...)` loop.
 */
val FirLoop.isDoWhileLoop: Boolean
    get() = this is FirDoWhileLoop

/**
 * Returns `true` if this element is a `try` expression.
 */
val FirElement.isTryExpression: Boolean
    get() = this is FirTryExpression

/**
 * Returns `true` if this element is a `return` expression.
 */
val FirElement.isReturnExpression: Boolean
    get() = this is FirReturnExpression

/**
 * Returns `true` if this element is a `throw` expression.
 */
val FirElement.isThrowExpression: Boolean
    get() = this is FirThrowExpression

/**
 * Returns `true` if this element is a lambda expression.
 */
val FirElement.isLambdaExpression: Boolean
    get() = this is FirAnonymousFunctionExpression && anonymousFunction.isLambda

/**
 * Returns `true` if this element is an anonymous object literal expression (`object { ... }`).
 */
val FirElement.isObjectLiteralExpression: Boolean
    get() = this is FirAnonymousObjectExpression
