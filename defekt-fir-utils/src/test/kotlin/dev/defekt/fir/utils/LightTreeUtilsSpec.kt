package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens
import org.junit.jupiter.api.Test

class LightTreeUtilsSpec {

    @Test
    fun `inspects modifiers, comments, leaves, textWithoutComments, lineRange, and sourceTextOf`() {
        val compiled = FirTestHarness.compile(
            """
                internal data class Box(val value: Int) {
                    private suspend fun compute(): Int {
                        // line comment
                        /* block comment */
                        return value + 1
                    }
                }
            """.trimIndent()
        )
        val tree = compiled.lightTree
        val boxClass = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
        val computeFun = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
            .single { it.name.asString() == "compute" }

        val classNode = checkNotNull(boxClass.source).lighterASTNode
        val funNode = checkNotNull(computeFun.source).lighterASTNode

        assertThat(tree.modifierList(classNode)).isNotNull()
        assertThat(tree.hasModifier(classNode, KtTokens.DATA_KEYWORD)).isTrue()
        assertThat(tree.hasModifier(classNode, KtTokens.SEALED_KEYWORD)).isFalse()
        assertThat(tree.visibilityModifier(classNode)).isEqualTo(KtTokens.INTERNAL_KEYWORD)

        assertThat(tree.hasModifier(funNode, KtTokens.SUSPEND_KEYWORD)).isTrue()
        assertThat(tree.visibilityModifier(funNode)).isEqualTo(KtTokens.PRIVATE_KEYWORD)

        assertThat(tree.hasComments(funNode)).isTrue()
        assertThat(tree.commentsIn(funNode)).hasSize(2)
        assertThat(tree.leafNodes(funNode).count()).isGreaterThan(5)

        val stripped = tree.textWithoutComments(funNode)
        assertThat(stripped).doesNotContain("line comment")
        assertThat(stripped).doesNotContain("block comment")
        assertThat(stripped).contains("return value + 1")

        assertThat(tree.lineRange(classNode)).isEqualTo(1..7)
        assertThat(tree.lineRange(funNode)).isEqualTo(2..6)
        assertThat(tree.sourceTextOf(computeFun)).contains("private suspend fun compute()")
    }
}
