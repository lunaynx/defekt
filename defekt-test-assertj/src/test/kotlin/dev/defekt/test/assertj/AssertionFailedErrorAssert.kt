package dev.defekt.test.assertj

import org.assertj.core.api.AbstractThrowableAssert
import org.opentest4j.AssertionFailedError

internal fun <T : Throwable> AbstractThrowableAssert<*, T>.isInstanceOfAssertionFailedError(): AssertionFailedErrorAssert {
    val _ = isInstanceOf(AssertionFailedError::class.java)
    return AssertionFailedErrorAssert(actual() as AssertionFailedError)
}

internal class AssertionFailedErrorAssert(actual: AssertionFailedError) :
    AbstractThrowableAssert<AssertionFailedErrorAssert, AssertionFailedError>(
        actual,
        AssertionFailedErrorAssert::class.java,
    ) {

    fun hasActual(actual: Any): AssertionFailedErrorAssert =
        apply {
            if (this.actual.actual.ephemeralValue != actual) {
                throw failureWithActualExpected(
                    this.actual.actual.ephemeralValue,
                    actual,
                    """Expected AssertionFailedError.actual to be "$actual" but was "${this.actual.actual.ephemeralValue}"""",
                )
            }
        }

    fun hasExpected(expected: Any): AssertionFailedErrorAssert =
        apply {
            if (this.actual.expected.ephemeralValue != expected) {
                throw failureWithActualExpected(
                    this.actual.expected.ephemeralValue,
                    expected,
                    """Expected AssertionFailedError.expected to be "$expected" but was "${this.actual.expected.ephemeralValue}"""",
                )
            }
        }
}
