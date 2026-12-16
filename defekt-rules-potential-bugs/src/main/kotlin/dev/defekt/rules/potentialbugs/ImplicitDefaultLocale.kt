package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isString
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.literalValueOrNull
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Prefer passing [java.util.Locale] explicitly than using implicit default value when formatting
 * strings or performing a case conversion.
 *
 * The default locale is almost always inappropriate for machine-readable text like HTTP headers.
 * For example, if locale with tag `ar-SA-u-nu-arab` is a current default then `%d` placeholders
 * will be evaluated to a number consisting of Eastern-Arabic (non-ASCII) digits.
 * [java.util.Locale.ROOT] is recommended for machine-readable output.
 *
 * <noncompliant>
 * String.format("Timestamp: %d", System.currentTimeMillis())
 * "Timestamp: %d".format(System.currentTimeMillis())
 * </noncompliant>
 *
 * <compliant>
 * String.format(Locale.ROOT, "Timestamp: %d", System.currentTimeMillis())
 * "Timestamp: %d".format(Locale.ROOT, System.currentTimeMillis())
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class ImplicitDefaultLocale(config: Config) :
    Rule(
        config,
        "Implicit default locale used for string processing. Consider using explicit locale."
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val symbol = functionCall.calleeSymbol() as? FirFunctionSymbol<*> ?: return
        if (symbol.callableId !in FORMAT_CALL_IDS) return
        if (symbol.valueParameterSymbols.firstOrNull()?.resolvedReturnType?.classId == LOCALE_CLASS_ID) return

        // skip constant format strings whose conversions are all locale-independent (issue #3821)
        val formatString = functionCall.formatStringOrNull()
        if (formatString != null && formatString.hasOnlyLocaleIndependentConversions()) return

        val reportNode = findQualifiedCallNode(functionCall)
        val callText = reportNode?.let { lightTree?.textOf(it) } ?: functionCall.calleeReference.name.asString()
        val message = "$callText uses implicitly default locale for string formatting."
        if (reportNode != null) {
            report(reportNode, message)
        } else {
            report(functionCall, message)
        }
    }

    private fun FirFunctionCall.formatStringOrNull(): String? {
        val receiver = extensionReceiver
        if (receiver != null && receiver.resolvedType.isString(session)) {
            return receiver.constantStringValueOrNull()
        }
        return arguments.firstOrNull()?.constantStringValueOrNull()
    }

    private fun FirExpression.constantStringValueOrNull(): String? {
        if (!isStringLiteral) return null
        return literalValueOrNull as? String
    }

    private fun findQualifiedCallNode(functionCall: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = functionCall.source?.lighterASTNode ?: return null
        val parent = tree.parent(node)
        val isQualifiedSelector = parent != null &&
            (
                parent.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                    parent.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
                ) &&
            tree.children(parent).lastOrNull { !tree.isWhitespaceOrComment(it) } == node
        return if (isQualifiedSelector) parent else node
    }

    private fun String.hasOnlyLocaleIndependentConversions(): Boolean =
        CONVERSION_REGEX.findAll(this)
            .map { it.groupValues[CONVERSION_GROUP_INDEX] }
            .all { it in LOCALE_INDEPENDENT_CONVERSIONS }

    private companion object {
        val FORMAT_CALL_IDS: Set<CallableId> = setOf(
            CallableId(FqName("kotlin.text"), Name.identifier("format")),
            CallableId(ClassId(FqName("java.lang"), Name.identifier("String")), Name.identifier("format")),
        )

        val LOCALE_CLASS_ID = ClassId(FqName("java.util"), Name.identifier("Locale"))

        // matches a java Formatter specifier; group 1 captures the conversion (e.g. d, X, tY, or %)
        val CONVERSION_REGEX = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?([tT][a-zA-Z]|[a-zA-Z%])""")
        const val CONVERSION_GROUP_INDEX = 1

        val LOCALE_INDEPENDENT_CONVERSIONS: Set<String> = setOf(
            "x", "X", "o", "a", "A", "b", "B", "h", "H", "s", "c", "n", "%",
        )
    }
}
