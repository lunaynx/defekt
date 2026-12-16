package dev.defekt.fir.utils

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class GlobToRegexAndStringExtensionsSpec {

    @Test
    fun `converts path and fqn globs to regex`() {
        val pathRegex = "foo.*.Bar?".pathGlobToRegex()
        assertThat(pathRegex.matches("foo.a.b.Bar1")).isTrue()
        assertThat(pathRegex.matches("foo.a.Bar12")).isFalse()

        val fqnRegex = "**.Composable".fullyQualifiedNameGlobToRegex()
        assertThat(fqnRegex.matches("androidx.compose.runtime.Composable")).isTrue()
        assertThat(fqnRegex.matches("Composable")).isFalse()

        val singleSegmentRegex = "*.Composable".fullyQualifiedNameGlobToRegex()
        assertThat(singleSegmentRegex.matches("foo.Composable")).isTrue()
        assertThat(singleSegmentRegex.matches("foo.bar.Composable")).isFalse()
    }

    @Test
    fun `detects trailing urls, markdown links, and kdoc references`() {
        assertThat("See https://kotlinlang.org/docs".lastArgumentMatchesUrl()).isTrue()
        assertThat("No link here".lastArgumentMatchesUrl()).isFalse()

        assertThat("See [Kotlin](https://kotlinlang.org).".lastArgumentMatchesMarkdownUrlSyntax()).isTrue()
        assertThat("Plain text".lastArgumentMatchesMarkdownUrlSyntax()).isFalse()

        assertThat("Refer to [Foo.bar].".lastArgumentMatchesKotlinReferenceUrlSyntax()).isTrue()
        assertThat("Plain text".lastArgumentMatchesKotlinReferenceUrlSyntax()).isFalse()
    }
}
