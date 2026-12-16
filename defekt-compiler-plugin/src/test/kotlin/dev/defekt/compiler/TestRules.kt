package dev.defekt.compiler

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleName
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.types.isMarkedNullable
import org.jetbrains.kotlin.fir.types.resolvedType

@Alias("RuntimePrintAlias")
internal class ForbiddenCallRule(config: Config) :
    Rule(config, "Flags calls to forbidden kotlin.io.println using FIR symbol resolution.") {

    override val ruleName: RuleName = RuleName("ForbiddenCall")

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        val callableId = functionCall.calleeReference.toResolvedCallableSymbol()?.callableId ?: return
        if (callableId.packageName.asString() == "kotlin.io" && callableId.callableName.asString() == "println") {
            report(functionCall, "Avoid calling println directly.")
        }
    }
}

internal class UnsafeNotNullRule(config: Config) :
    Rule(config, "Flags !! operator applied to nullable expressions using FIR ConeType resolution.") {

    override val ruleName: RuleName = RuleName("UnsafeNotNull")

    override val mppCheckerKind: MppCheckerKind = MppCheckerKind.Platform

    override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
        super.visitCheckNotNullCall(checkNotNullCall)
        val arg = checkNotNullCall.argumentList.arguments.firstOrNull() ?: return
        if (arg.resolvedType.isMarkedNullable) {
            report(checkNotNullCall, "Avoid unsafe !! on nullable expression.")
        }
    }
}

internal class ForbiddenSuppressTestRule(config: Config) :
    Rule(config, "Sample ForbiddenSuppress rule that cannot be suppressed via @Suppress.") {

    override val ruleName: RuleName = RuleName("ForbiddenSuppress")

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        val callableId = functionCall.calleeReference.toResolvedCallableSymbol()?.callableId ?: return
        if (callableId.callableName.asString() == "triggerForbiddenSuppress") {
            report(functionCall, "ForbiddenSuppress finding cannot be suppressed.")
        }
    }
}

internal class TestRuleSetProvider : RuleSetProvider {
    override val ruleSetId: RuleSetId = RuleSetId("testrules")

    override fun instance(): RuleSet = RuleSet(
        id = ruleSetId,
        rules = listOf(
            ::ForbiddenCallRule,
            ::UnsafeNotNullRule,
            ::ForbiddenSuppressTestRule,
        ),
    )
}
