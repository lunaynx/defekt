package dev.defekt.rules.ruleauthors

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

private val API_STUBS = """
    package dev.defekt.api

    interface Config
    class DefektFileContext {
        fun nameSourceOf(declaration: org.jetbrains.kotlin.fir.declarations.FirDeclaration): org.jetbrains.kotlin.KtSourceElement? = null
    }
    class Entity {
        companion object {
            fun from(element: org.jetbrains.kotlin.fir.FirElement, context: DefektFileContext): Entity = Entity()
            fun from(source: org.jetbrains.kotlin.KtSourceElement, context: DefektFileContext): Entity = Entity()
            fun atName(declaration: org.jetbrains.kotlin.fir.declarations.FirDeclaration, context: DefektFileContext): Entity = Entity()
        }
    }
    class Finding(val entity: Entity, val message: String)
    abstract class Rule(val config: Config, val description: String) {
        protected val fileContext: DefektFileContext get() = DefektFileContext()
        protected fun report(finding: Finding) {}
    }
""".trimIndent()

private val FIR_STUBS = """
    package org.jetbrains.kotlin

    interface KtSourceElement
""".trimIndent()

private val FIR_DECL_STUBS = """
    package org.jetbrains.kotlin.fir

    interface FirElement {
        val source: org.jetbrains.kotlin.KtSourceElement? get() = null
    }
""".trimIndent()

private val FIR_DECLARATIONS_STUBS = """
    package org.jetbrains.kotlin.fir.declarations

    import org.jetbrains.kotlin.fir.FirElement

    interface FirDeclaration : FirElement
    interface FirNamedFunction : FirDeclaration
    interface FirRegularClass : FirDeclaration
""".trimIndent()

internal class UseEntityAtNameSpec {

    private val rule = UseEntityAtName(Config.empty)

    private fun lintWithStubs(code: String) =
        rule.lint(code, API_STUBS, FIR_STUBS, FIR_DECL_STUBS, FIR_DECLARATIONS_STUBS)

    @Test
    fun `should not report calls when there's no declaration or nameSourceOf involved`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.FirElement

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(element: FirElement) {
                    report(Finding(Entity.from(element, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).isEmpty()
    }

    @Test
    fun `should not report calls when atName is already used`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(declaration: FirNamedFunction) {
                    report(Finding(Entity.atName(declaration, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).isEmpty()
    }

    @Test
    fun `should report calls where Entity from is passed a FirDeclaration in a Rule subclass`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(declaration: FirNamedFunction) {
                    report(Finding(Entity.from(declaration, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).singleElement()
            .hasMessage("Recommended to use Entity.atName(declaration, fileContext) instead.")
            .hasTextLocation("from")
    }

    @Test
    fun `should report calls where nameSourceOf is used directly with bang`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.declarations.FirDeclaration

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(declaration: FirDeclaration) {
                    report(Finding(Entity.from(fileContext.nameSourceOf(declaration)!!, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).singleElement()
            .hasMessage("Recommended to use Entity.atName(declaration, fileContext) instead.")
            .hasTextLocation("from")
    }

    @Test
    fun `should report calls where nameSourceOf is used with double-bang`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.declarations.FirDeclaration

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(declaration: FirDeclaration) {
                    report(Finding(Entity.from(fileContext.nameSourceOf(declaration)!!!!, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).singleElement()
            .hasMessage("Recommended to use Entity.atName(declaration, fileContext) instead.")
            .hasTextLocation("from")
    }

    @Test
    fun `should report calls where nameSourceOf is used with elvis fallback`() {
        val code = """
            import dev.defekt.api.Config
            import dev.defekt.api.Entity
            import dev.defekt.api.Finding
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.KtSourceElement
            import org.jetbrains.kotlin.fir.declarations.FirDeclaration

            class MyRule(config: Config) : Rule(config, "desc") {
                fun f(declaration: FirDeclaration, fallback: KtSourceElement) {
                    report(Finding(Entity.from(fileContext.nameSourceOf(declaration) ?: fallback, fileContext), "message"))
                }
            }
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).singleElement()
            .hasMessage("Recommended to use Entity.atName(declaration, fileContext) instead.")
            .hasTextLocation("from")
    }

    @Test
    fun `should report calls in Rule extension functions`() {
        val code = """
            import dev.defekt.api.DefektFileContext
            import dev.defekt.api.Entity
            import dev.defekt.api.Rule
            import org.jetbrains.kotlin.fir.declarations.FirRegularClass

            fun Rule.buildEntity(declaration: FirRegularClass, ctx: DefektFileContext): Entity =
                Entity.from(declaration, ctx)
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).singleElement()
            .hasMessage("Recommended to use Entity.atName(declaration, ctx) instead.")
            .hasTextLocation("from")
    }

    @Test
    fun `should not report calls outside Rule subclasses for plain Entity from`() {
        val code = """
            import dev.defekt.api.DefektFileContext
            import dev.defekt.api.Entity
            import org.jetbrains.kotlin.fir.declarations.FirRegularClass

            fun buildEntity(declaration: FirRegularClass, ctx: DefektFileContext): Entity =
                Entity.from(declaration, ctx)
        """.trimIndent()
        val findings = lintWithStubs(code)
        assertThat(findings).isEmpty()
    }
}
