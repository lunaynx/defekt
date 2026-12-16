package dev.defekt.test.assertj

import dev.defekt.api.Finding
import dev.defekt.api.Location
import dev.defekt.api.SourceLocation
import dev.defekt.api.TextLocation
import org.assertj.core.annotation.CheckReturnValue
import org.assertj.core.api.AbstractAssert
import org.assertj.core.api.AbstractListAssert
import org.jetbrains.kotlin.KtLightSourceElement
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * Creates an AssertJ [FindingsAssert] entry point for [findings].
 */
@CheckReturnValue
fun assertThat(findings: List<Finding>): FindingsAssert = FindingsAssert(findings)

/**
 * Creates an AssertJ [FindingAssert] entry point for a single [finding].
 */
@CheckReturnValue
fun assertThat(finding: Finding?): FindingAssert = FindingAssert(finding)

/**
 * AssertJ list assertions for a list of defekt [Finding]s.
 */
class FindingsAssert(actual: List<Finding>) :
    AbstractListAssert<FindingsAssert, List<Finding>, Finding, FindingAssert>(actual, FindingsAssert::class.java) {

    override fun newAbstractIterableAssert(iterable: MutableIterable<Finding>): FindingsAssert =
        FindingsAssert(iterable.toList())

    override fun toAssert(value: Finding?, description: String?): FindingAssert =
        FindingAssert(value).`as`(description)
}

/**
 * AssertJ assertions for a single defekt [Finding].
 */
class FindingAssert(val actual: Finding?) :
    AbstractAssert<FindingAssert, Finding>(actual, FindingAssert::class.java) {

    /**
     * Verifies that the finding's message equals [expectedMessage].
     */
    fun hasMessage(expectedMessage: String): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            if (finding.message != expectedMessage) {
                throw failureWithActualExpected(
                    finding.message,
                    expectedMessage,
                    """Expected message "$expectedMessage" but actual message was "${finding.message}"""",
                )
            }
        }

    /**
     * Verifies that the finding has no recorded suppress reasons.
     */
    fun noSuppress(): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            if (finding.suppressReasons.isNotEmpty()) {
                throw failureWithActualExpected(
                    finding.suppressReasons,
                    emptyList<String>(),
                    "Expect no suppressions but ${finding.suppressReasons} was found",
                )
            }
        }

    /**
     * Verifies that the finding starts at 1-based [line] and [column].
     */
    fun hasStartSourceLocation(line: Int, column: Int): FindingAssert =
        hasStartSourceLocation(SourceLocation(line, column))

    /**
     * Verifies that the finding starts at [expected].
     */
    fun hasStartSourceLocation(expected: SourceLocation): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            val actualLocation = finding.location.source
            if (actualLocation != expected) {
                val code = finding.sourceTextOrNull()
                if (code != null) {
                    assertSourceLocationInRange(code, expected)
                    throw failureWithActualExpected(
                        code.addPinAt(actualLocation),
                        code.addPinAt(expected),
                        "Expected start source location to be $expected but was $actualLocation",
                    )
                }
                throw failureWithActualExpected(
                    actualLocation,
                    expected,
                    "Expected start source location to be $expected but was $actualLocation",
                )
            }
        }

    /**
     * Verifies that the finding ends at 1-based [line] and [column].
     */
    fun hasEndSourceLocation(line: Int, column: Int): FindingAssert =
        hasEndSourceLocation(SourceLocation(line, column))

    /**
     * Verifies that the finding ends at [expected].
     */
    fun hasEndSourceLocation(expected: SourceLocation): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            val actualLocation = finding.location.endSource
            if (actualLocation != expected) {
                val code = finding.sourceTextOrNull()
                if (code != null) {
                    assertSourceLocationInRange(code, expected)
                    throw failureWithActualExpected(
                        code.addPinAt(actualLocation),
                        code.addPinAt(expected),
                        "Expected end source location to be $expected but was $actualLocation",
                    )
                }
                throw failureWithActualExpected(
                    actualLocation,
                    expected,
                    "Expected end source location to be $expected but was $actualLocation",
                )
            }
        }

    /**
     * Verifies that the finding spans character offsets [expected].
     */
    fun hasTextLocation(expected: Pair<Int, Int>): FindingAssert =
        hasTextLocation(TextLocation(expected.first, expected.second))

    /**
     * Verifies that the finding spans [expected].
     */
    fun hasTextLocation(expected: TextLocation): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            val actualLocation = finding.location.text
            if (actualLocation != expected) {
                val code = finding.sourceTextOrNull()
                if (code != null) {
                    assertTextLocationInRange(code, expected)
                    throw failureWithActualExpected(
                        code.substring(actualLocation.start, actualLocation.end),
                        code.substring(expected.start, expected.end),
                        "Expected text location to be $expected but was $actualLocation",
                    )
                }
                throw failureWithActualExpected(
                    actualLocation,
                    expected,
                    "Expected text location to be $expected but was $actualLocation",
                )
            }
        }

    /**
     * Verifies that the finding spans the unique occurrence of [expected] in the source text.
     */
    fun hasTextLocation(expected: String): FindingAssert =
        apply {
            val finding = requireActualNotNull()
            val code = checkNotNull(finding.sourceTextOrNull()) {
                "Source text is not available for finding $finding; cannot match snippet \"$expected\"."
            }
            val index = code.indexOf(expected)
            require(index >= 0) { """The snippet "$expected" doesn't exist in the code""" }
            require(code.indexOf(expected, index + 1) < 0) {
                """The snippet "$expected" appears multiple times in the code"""
            }
            val _ = hasTextLocation(TextLocation(index, index + expected.length))
        }

    private fun requireActualNotNull(): Finding {
        isNotNull()
        return checkNotNull(actual)
    }
}

private val Finding.location: Location
    get() = entity.location

private fun Finding.sourceTextOrNull(): String? {
    val lightSource = entity.source as? KtLightSourceElement
    if (lightSource != null) {
        return lightSource.treeStructure.toString(lightSource.treeStructure.root).toString()
    }
    val path = entity.location.path
    return if (path.isRegularFile()) path.readText() else null
}

private fun String.addPinAt(sourceLocation: SourceLocation): String =
    lines().toMutableList().apply {
        val line = this[sourceLocation.line - 1]
        this[sourceLocation.line - 1] = line.replaceRange(sourceLocation.column - 1, sourceLocation.column - 1, "📍")
    }.joinToString("\n")

// inline keeps helper frames out of assertion failure stack traces
@Suppress("NOTHING_TO_INLINE")
private inline fun assertSourceLocationInRange(code: String, sourceLocation: SourceLocation) {
    val lines = code.lines()
    if (sourceLocation.line - 1 >= lines.count()) {
        throw IndexOutOfBoundsException(
            "The line ${sourceLocation.line} doesn't exist in the file. The file has ${lines.count()} lines"
        )
    }
    if (sourceLocation.column - 1 > lines[sourceLocation.line - 1].count()) {
        throw IndexOutOfBoundsException(
            "The column ${sourceLocation.column} doesn't exist in the line ${sourceLocation.line}. " +
                "The line has ${lines[sourceLocation.line - 1].count() + 1} columns"
        )
    }
}

// inline keeps helper frames out of assertion failure stack traces
@Suppress("NOTHING_TO_INLINE")
private inline fun assertTextLocationInRange(file: String, textLocation: TextLocation) {
    if (textLocation.start > file.count()) {
        throw IndexOutOfBoundsException(
            "The character ${textLocation.start} doesn't exist in the file. The file has ${file.count()} characters"
        )
    }
    if (textLocation.end > file.count()) {
        throw IndexOutOfBoundsException(
            "The character ${textLocation.end} doesn't exist in the file. The file has ${file.count()} characters"
        )
    }
}
