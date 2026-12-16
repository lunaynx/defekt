package dev.defekt.test.assertj

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Location
import dev.defekt.api.Rule
import dev.defekt.api.RuleName
import dev.defekt.api.SourceLocation
import dev.defekt.api.TextLocation
import dev.defekt.test.lint
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.io.path.Path

class FindingAssertSpec {

    private val sampleCode = """
        fun test() {
            val a = 1
            val b = 2
            fun foo() {
                val b = 2
            }
        }
    """.trimIndent()

    private val finding: Finding = run {
        val rule = object : Rule(Config.empty, "Test rule.") {
            override val ruleName: RuleName = RuleName("TestRule")

            override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                if (namedFunction.name.asString() == "test") {
                    val entity = Entity(
                        signature = fileContext.signatureOf(namedFunction),
                        location = fileContext.locationOf(0, 10),
                        source = namedFunction.source,
                        element = namedFunction,
                    )
                    report(Finding(entity = entity, message = "TestMessage"))
                }
            }
        }
        rule.lint(sampleCode).single()
    }

    private fun syntheticFinding(suppressReasons: List<String> = emptyList()): Finding =
        Finding(
            entity = Entity(
                signature = "TestSignature",
                location = Location(
                    source = SourceLocation(1, 1),
                    endSource = SourceLocation(1, 11),
                    text = TextLocation(0, 10),
                    path = Path("NonExistent.kt"),
                ),
            ),
            message = "TestMessage",
            suppressReasons = suppressReasons,
        )

    @Nested
    inner class ListAssertions {
        @Test
        fun `supports standard AssertJ list operations on FindingsAssert`() {
            val _ = assertThat(listOf(finding))
                .hasSize(1)
                .singleElement()
                .hasMessage("TestMessage")
                .hasStartSourceLocation(1, 1)
                .hasEndSourceLocation(1, 11)
                .hasTextLocation("fun test()")
            assertThat(emptyList<Finding>()).isEmpty()
        }
    }

    @Nested
    inner class Message {
        @Test
        fun `hasMessage with null value`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(null).hasMessage("") }
                .isExactlyInstanceOf(AssertionError::class.java)
                .hasMessage("${System.lineSeparator()}Expecting actual not to be null")
        }

        @Test
        fun hasMessage() {
            val _ = FindingAssert(finding).hasMessage("TestMessage")
        }

        @Test
        fun `hasMessage failing`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasMessage("Other Message") }
                .isInstanceOfAssertionFailedError()
                .hasMessage("""Expected message "Other Message" but actual message was "TestMessage"""")
                .hasActual("TestMessage")
                .hasExpected("Other Message")
        }
    }

    @Nested
    inner class Suppress {
        @Test
        fun `noSuppress with null value`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(null).noSuppress() }
                .isExactlyInstanceOf(AssertionError::class.java)
                .hasMessage("${System.lineSeparator()}Expecting actual not to be null")
        }

        @Test
        fun `noSuppress without Suppression`() {
            val _ = FindingAssert(syntheticFinding()).noSuppress()
        }

        @Test
        fun `noSuppress with 1 Suppression`() {
            val suppressed = syntheticFinding(suppressReasons = listOf("reason1"))
            val _ = assertThatThrownBy { val _ = FindingAssert(suppressed).noSuppress() }
                .isInstanceOfAssertionFailedError()
                .hasMessage("Expect no suppressions but [reason1] was found")
                .hasActual(listOf("reason1"))
                .hasExpected(emptyList<String>())
        }
    }

    @Nested
    inner class SourceLocationChecks {
        @Test
        fun `hasStartSourceLocation passes and renders pin diff on failure`() {
            val _ = FindingAssert(finding).hasStartSourceLocation(1, 1)
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasStartSourceLocation(2, 5) }
                .isInstanceOfAssertionFailedError()
                .hasMessage("Expected start source location to be 2:5 but was 1:1")
                .hasActual(
                    """
                        📍fun test() {
                            val a = 1
                            val b = 2
                            fun foo() {
                                val b = 2
                            }
                        }
                    """.trimIndent()
                )
                .hasExpected(
                    """
                        fun test() {
                            📍val a = 1
                            val b = 2
                            fun foo() {
                                val b = 2
                            }
                        }
                    """.trimIndent()
                )
        }

        @Test
        fun `hasEndSourceLocation passes and renders pin diff on failure`() {
            val _ = FindingAssert(finding).hasEndSourceLocation(1, 11)
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasEndSourceLocation(2, 14) }
                .isInstanceOfAssertionFailedError()
                .hasMessage("Expected end source location to be 2:14 but was 1:11")
        }

        @Test
        fun `hasStartSourceLocation failing when expected line doesn't exist`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasStartSourceLocation(SourceLocation(20, 1)) }
                .isInstanceOf(IndexOutOfBoundsException::class.java)
                .hasMessage("The line 20 doesn't exist in the file. The file has 7 lines")
        }
    }

    @Nested
    inner class TextLocationChecks {
        @Test
        fun `hasTextLocation supports TextLocation, Pair, and unique snippet String`() {
            val _ = FindingAssert(finding).hasTextLocation(TextLocation(0, 10))
            val _ = FindingAssert(finding).hasTextLocation(0 to 10)
            val _ = FindingAssert(finding).hasTextLocation("fun test()")
        }

        @Test
        fun `hasTextLocation failing shows actual and expected substrings`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasTextLocation("val a = 1") }
                .isInstanceOfAssertionFailedError()
                .hasMessage("Expected text location to be 17:26 but was 0:10")
                .hasActual("fun test()")
                .hasExpected("val a = 1")
        }

        @Test
        fun `hasTextLocationString validates missing and duplicate snippets`() {
            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasTextLocation("val c = 3") }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("""The snippet "val c = 3" doesn't exist in the code""")

            val _ = assertThatThrownBy { val _ = FindingAssert(finding).hasTextLocation("val b = 2") }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("""The snippet "val b = 2" appears multiple times in the code""")
        }
    }
}
