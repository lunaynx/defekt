package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class FirFunctionMatcherSpec {

    @TestFactory
    fun `parses function signatures accurately`(): List<DynamicTest> =
        listOf(
            "java.time.LocalDate.now" to FirFunctionMatcher.NameOnly("java.time.LocalDate.now"),
            "java.time.LocalDate.now()" to FirFunctionMatcher.WithParameters("java.time.LocalDate.now", emptyList()),
            "java.time.LocalDate.now(): java.time.LocalDate" to FirFunctionMatcher.WithParameters(
                "java.time.LocalDate.now",
                emptyList(),
                "java.time.LocalDate",
            ),
            "java.time.LocalDate.now(java.time.Clock)" to FirFunctionMatcher.WithParameters(
                "java.time.LocalDate.now",
                listOf("java.time.Clock"),
            ),
            "java.time.LocalDate.of(kotlin.Int, kotlin.Int, kotlin.Int)" to FirFunctionMatcher.WithParameters(
                "java.time.LocalDate.of",
                listOf("kotlin.Int", "kotlin.Int", "kotlin.Int"),
            ),
            "dev.defekt.SomeClass.`some , method`(kotlin.String)" to FirFunctionMatcher.WithParameters(
                "dev.defekt.SomeClass.some , method",
                listOf("kotlin.String"),
            ),
            "hello((Bar, Foo) -> Unit, (Bar) -> Bar, Foo, () -> Foo)" to FirFunctionMatcher.WithParameters(
                "hello",
                listOf("kotlin.Function2", "kotlin.Function1", "Foo", "kotlin.Function0"),
            ),
            "hello((Bar, (Bar) -> Unit) -> (Bar) -> Foo, () -> Unit)" to FirFunctionMatcher.WithParameters(
                "hello",
                listOf("kotlin.Function2", "kotlin.Function0"),
            ),
            "hello((Bar) -> Unit, Bar.(Foo) -> Foo, Bar.() -> Unit)" to FirFunctionMatcher.WithParameters(
                "hello",
                listOf("kotlin.Function1", "kotlin.Function2", "kotlin.Function1"),
            ),
        ).map { (signature, expected) ->
            dynamicTest("parses $signature") {
                assertThat(FirFunctionMatcher.fromFunctionSignature(signature)).isEqualTo(expected)
            }
        }

    @Test
    fun `throws on malformed signature`() {
        assertThatThrownBy { FirFunctionMatcher.fromFunctionSignature("") }
            .isInstanceOf(IllegalStateException::class.java)
        assertThatThrownBy { FirFunctionMatcher.fromFunctionSignature("foo(kotlin.String") }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Nested
    inner class MatchingFunctions {

        @ParameterizedTest
        @CsvSource(
            "fun toString() = Unit,                            toString,                                  true",
            "fun toString(hello: String) = Unit,               toString,                                  true",
            "fun toString(vararg hello: String) = Unit,        toString,                                  true",
            "fun compare() = Unit,                             toString,                                  false",
            "fun toString() = Unit,                            toString(),                                true",
            "fun toString(hello: String) = Unit,               toString(),                                false",
            "fun toString(hello: String) = Unit,               toString(kotlin.String),                   true",
            "fun toString(vararg hello: String) = Unit,        toString(vararg kotlin.String),            true",
            "fun toString(hello: String) = Unit,               toString(vararg kotlin.String),            false",
            "'fun toString(hello: String, world: Int) = Unit', 'toString(kotlin.String, kotlin.Int)',     true",
            "fun toString(hello: String) = Unit,               toString(String),                          false",
            "fun foo(a: () -> String) {},                      foo(() -> kotlin.String),                  true",
            "fun foo(a: (String) -> String) {},                foo(() -> kotlin.String),                  false",
            "fun foo(a: (Int) -> Unit) {},                     foo((kotlin.String) -> Unit),              true",
            "fun String.foo() {},                              foo(kotlin.String),                        true",
            "fun String.foo(a: Int) {},                        'foo(kotlin.String, kotlin.Int)',          true",
            "'fun <T, U> foo(a: T, b: U) {}',                  'foo(T, U)',                               true",
            "'fun <T, U> foo(a: U, b: T) {}',                  'foo(T, U)',                               false",
            "'fun <T, U> T.foo(a: U) {}',                      'foo(T, U)',                               true",
            "fun produce(): String = \"ok\",                   produce(): kotlin.String,                  true",
            "fun produce(): Int = 1,                           produce(): kotlin.String,                  false",
        )
        fun `matches top-level function declarations`(code: String, pattern: String, expected: Boolean) {
            val compiled = FirTestHarness.compile("package dev.defekt\n$code")
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
            val matcher = FirFunctionMatcher.fromFunctionSignature(pattern)

            assertThat(matcher.match(fn, compiled.session)).isEqualTo(expected)
        }

        @ParameterizedTest
        @CsvSource(
            "fun bar(), class BarClass, dev.defekt.BarClass.bar, true",
            "fun bar(p: String), class BarClass, dev.defekt.BarClass.bar, true",
            "fun bar(), class BarClass, dev.defekt.BarClass.bar(), true",
            "fun bar(p: String), class BarClass, dev.defekt.BarClass.bar(kotlin.String), true",
            "fun bar(p: T), class BarClass<T>, dev.defekt.BarClass.bar(T), true",
            "fun T.bar(), class BarClass<T>, dev.defekt.BarClass.bar(T), true",
            "'fun <V> bar(p1: V, p2: T)', class BarClass<T>, 'dev.defekt.BarClass.bar(V, T)', true",
            "fun bar(p: String), class BarClass, dev.defekt.BarClass.bar(kotlin.Int), false",
            "'fun <V> bar(p1: V, p2: T)', class BarClass<T>, 'dev.defekt.BarClass.bar(T, V)', false",
        )
        fun `matches class member functions`(
            functionSignature: String,
            classSignature: String,
            pattern: String,
            expected: Boolean,
        ) {
            val compiled = FirTestHarness.compile(
                """
                    package dev.defekt

                    $classSignature {
                        $functionSignature {}
                    }
                """.trimIndent()
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
            val matcher = FirFunctionMatcher.fromFunctionSignature(pattern)

            assertThat(matcher.match(fn, compiled.session)).isEqualTo(expected)
            assertThat(matcher.match(fn.symbol, compiled.session)).isEqualTo(expected)
        }
    }
}
