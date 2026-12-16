package dev.defekt.metrics

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.junit.jupiter.api.Test

class LinesOfCodeSpec {

    @Test
    fun `excludes blank lines, line comments, block comments, and kdoc`() {
        val compiled = FirTestHarness.compile(
            """
                // file comment
                package sample

                /**
                 * Class KDoc spanning
                 * multiple lines.
                 */
                class Counter {
                    /* block
                       comment */
                    fun increment(x: Int): Int {
                        // inline comment
                        val next = x + 1

                        return next // trailing comment still counts code line
                    }
                }
            """.trimIndent()
        )

        val counterClass = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
        val incrementFun = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()

        // file code lines: package, class Counter {, fun increment..., val next..., return next..., }, }
        assertThat(compiled.fileContext.linesOfCode()).isEqualTo(7)
        assertThat(counterClass.linesOfCode(compiled.lightTree)).isEqualTo(6)
        assertThat(incrementFun.linesOfCode(compiled.lightTree)).isEqualTo(4)
    }

    @Test
    fun `returns zero for comment-only file`() {
        val compiled = FirTestHarness.compile(
            """
                // only comments
                /* nothing executable */
                /** kdoc only */
            """.trimIndent()
        )

        assertThat(compiled.fileContext.linesOfCode()).isEqualTo(0)
    }
}
