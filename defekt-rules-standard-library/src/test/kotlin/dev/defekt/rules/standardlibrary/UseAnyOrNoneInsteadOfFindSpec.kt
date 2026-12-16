package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class UseAnyOrNoneInsteadOfFindSpec {
    val subject = UseAnyOrNoneInsteadOfFind(Config.empty)

    @Test
    @DisplayName("Reports collections.find != null")
    fun reportCollectionsFindNotEqualToNull() {
        val code = "val x = listOf(1, 2, 3).find { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).singleElement()
            .hasMessage("Use 'any' instead of 'find'")
    }

    @Test
    @DisplayName("Reports sequences.find != null")
    fun reportSequencesFindNotEqualToNull() {
        val code = "val x = sequenceOf(1, 2, 3).find { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    @DisplayName("Reports text.find != null")
    fun reportTextFindNotEqualToNull() {
        val code = "val x = \"123\".find { it == '4' } != null"
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    @DisplayName("Reports collections.firstOrNull != null")
    fun reportCollectionsFirstOrNullNotEqualToNull() {
        val code = "val x = arrayOf(1, 2, 3).firstOrNull { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).singleElement()
            .hasMessage("Use 'any' instead of 'firstOrNull'")
    }

    @Test
    @DisplayName("Reports sequences.firstOrNull != null")
    fun reportSequencesFirstOrNullNotEqualToNull() {
        val code = "val x = sequenceOf(1, 2, 3).firstOrNull { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    @DisplayName("Reports text.firstOrNull != null")
    fun reportTextFirstOrNullNotEqualToNull() {
        val code = "val x = \"123\".firstOrNull { it == '4' } != null"
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    @DisplayName("Reports collections.find == null")
    fun reportCollectionsFindEqualToNull() {
        val code = "val x = setOf(1, 2, 3).find { it == 4 } == null"
        val actual = subject.lint(code)
        assertThat(actual).singleElement()
            .hasMessage("Use 'none' instead of 'find'")
    }

    @Test
    @DisplayName("Reports null != collections.find")
    fun reportNullNotEqualToCollectionsFind() {
        val code = "val x = null != listOf(1, 2, 3).find { it == 4 }"
        val actual = subject.lint(code)
        assertThat(actual).singleElement()
            .hasMessage("Use 'any' instead of 'find'")
    }

    @Test
    @DisplayName("Reports collections.find != null in extension")
    fun reportCollectionsFindNotEqualToNullInExtension() {
        val code = "fun List<Int>.test(): Boolean = find { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    @DisplayName("Reports collections.lastOrNull != null")
    fun reportCollectionsLastOrNullNotEqualToNull() {
        val code = "val x = listOf(1, 2, 3).lastOrNull { it == 4 } != null"
        val actual = subject.lint(code)
        assertThat(actual).singleElement()
            .hasMessage("Use 'any' instead of 'lastOrNull'")
    }

    @Test
    @DisplayName("Does not report collections.find")
    fun noReportCollectionsFind() {
        val code = "val x = listOf(1, 2, 3).find { it == 4 }"
        val actual = subject.lint(code)
        assertThat(actual).isEmpty()
    }
}
