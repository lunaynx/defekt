package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag
import org.junit.jupiter.api.Test

class KDocParserSpec {

    @Test
    fun `parses default section and tags`() {
        val raw = """
            /**
             * Computes the sum of two numbers.
             *
             * @param a first operand
             * @param [b] second operand
             * @return the sum
             * @throws IllegalArgumentException when overflow occurs
             * @customTag custom detail
             */
        """.trimIndent()

        val parsed = parseKDoc(raw)

        assertThat(parsed.rawText).isEqualTo(raw)
        assertThat(parsed.defaultSection.name).isNull()
        assertThat(parsed.defaultSection.content).isEqualTo("Computes the sum of two numbers.")
        assertThat(parsed.tags).hasSize(5)
        assertThat(parsed.hasTag("param")).isTrue()
        assertThat(parsed.hasTag("@PARAM")).isTrue()
        assertThat(parsed.hasTag("since")).isFalse()

        val paramTags = parsed.findTagsByName("param")
        assertThat(paramTags).hasSize(2)
        assertThat(paramTags[0].subjectName).isEqualTo("a")
        assertThat(paramTags[0].content).isEqualTo("first operand")
        assertThat(paramTags[0].knownTag).isEqualTo(KDocKnownTag.PARAM)
        assertThat(paramTags[1].subjectName).isEqualTo("b")
        assertThat(paramTags[1].content).isEqualTo("second operand")

        val returnTag = parsed.findTagByName("return")
        assertThat(returnTag?.subjectName).isNull()
        assertThat(returnTag?.content).isEqualTo("the sum")

        val throwsTag = parsed.findTagByName("throws")
        assertThat(throwsTag?.subjectName).isEqualTo("IllegalArgumentException")
        assertThat(throwsTag?.content).isEqualTo("when overflow occurs")

        val customTag = parsed.findTagByName("customTag")
        assertThat(customTag?.knownTag).isNull()
        assertThat(customTag?.content).isEqualTo("custom detail")
    }

    @Test
    fun `parses constructor section separately from default section`() {
        val raw = """
            /**
             * Class description.
             *
             * @property value stored value
             * @constructor Creates a new instance.
             * @param value initial value
             */
        """.trimIndent()

        val parsed = parseKDoc(raw)

        assertThat(parsed.sections).hasSize(2)
        assertThat(parsed.defaultSection.content).isEqualTo("Class description.")
        assertThat(parsed.defaultSection.tags).hasSize(1)
        assertThat(parsed.sections[1].name).isEqualTo("constructor")
        assertThat(parsed.sections[1].content).isEqualTo("Creates a new instance.")
        assertThat(parsed.sections[1].tags.single().subjectName).isEqualTo("value")
        assertThat(parsed.tags).hasSize(2)
    }

    @Test
    fun `extracts kdocFor elements, comments, and allKDocs from LightTreeContext`() {
        val compiled = FirTestHarness.compile(
            """
                // file header comment
                /**
                 * Sample class doc.
                 */
                class Sample {
                    /**
                     * Sample function doc.
                     * @param x input value
                     */
                    fun work(x: Int): Int {
                        /* inline block comment */
                        return x + 1
                    }

                    fun undocumented() = Unit
                }
            """.trimIndent()
        )

        val sampleClass = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
        val functions = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
        val workFun = functions.single { it.name.asString() == "work" }
        val undocFun = functions.single { it.name.asString() == "undocumented" }

        val classDoc = compiled.lightTree.kdocFor(sampleClass)
        assertThat(classDoc?.defaultSection?.content).isEqualTo("Sample class doc.")

        val funDoc = compiled.lightTree.kdocFor(workFun)
        assertThat(funDoc?.defaultSection?.content).isEqualTo("Sample function doc.")
        assertThat(funDoc?.findTagByName("param")?.subjectName).isEqualTo("x")

        assertThat(compiled.lightTree.kdocFor(undocFun)).isNull()
        assertThat(compiled.lightTree.allKDocs()).hasSize(2)
        assertThat(compiled.lightTree.comments()).hasSize(4)
    }
}
