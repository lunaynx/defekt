package dev.defekt.rules.emptyblocks

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

internal class EmptyDefaultConstructorSpec {

    @Test
    fun emptyConstructor() {
        val code = """
            class EmptyConstructor()
        """.trimIndent()
        val _ = assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).hasSize(1)
    }

    @Test
    fun emptyPrimaryConstructor() {
        val code = """
            class EmptyPrimaryConstructor constructor()
        """.trimIndent()
        val _ = assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).hasSize(1)
    }

    @Test
    fun emptyPublicPrimaryConstructor() {
        val code = """
            class EmptyPublicPrimaryConstructor public constructor()
        """.trimIndent()
        val _ = assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).hasSize(1)
    }

    @Test
    fun primaryConstructorWithParameter() {
        val code = """
            class PrimaryConstructorWithParameter constructor(x: Int)
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun primaryConstructorWithAnnotation() {
        val code = """
            class PrimaryConstructorWithAnnotation @SafeVarargs constructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun privatePrimaryConstructor() {
        val code = """
            class PrivatePrimaryConstructor private constructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun emptyConstructorIsCalled() {
        val code = """
            class EmptyConstructorIsCalled() {

                constructor(i: Int) : this()
            }
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun `should not report empty constructors for classes with expect keyword - #1362`() {
        val code = """
            expect class NeedsConstructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun `should not report empty constructors for classes with actual - #1362`() {
        val code = """
            actual class NeedsConstructor actual constructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun `should not report empty constructors for annotation classes with expect keyword - #1362`() {
        val code = """
            expect annotation class NeedsConstructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }

    @Test
    fun `should not report empty constructors for annotation classes with actual - #1362`() {
        val code = """
            actual annotation class NeedsConstructor actual constructor()
        """.trimIndent()
        assertThat(EmptyDefaultConstructor(Config.empty).lint(code)).isEmpty()
    }
}
