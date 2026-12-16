package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.junit.jupiter.api.Test

class FirDeclarationUtilsSpec {

    @Test
    fun `inspects class, function, property, visibility, and annotation helpers`() {
        val compiled = FirTestHarness.compile(
            """
                package demo

                annotation class Marker

                interface Contract {
                    fun run()
                }

                sealed class Hierarchy {
                    data class Leaf(val x: Int) : Hierarchy()
                    companion object {
                        const val CONST_VAL = 42
                    }
                }

                enum class Color { RED }

                object Singleton {
                    lateinit var lateProp: String
                    val delegated: String by lazy { "ok" }
                    val constantLiteral = 10
                }

                open class Base {
                    protected open fun greet(): String = "hi"
                    inner class Inner
                }

                @Marker
                class Derived : Base() {
                    override fun greet(): String = "hello"
                    override fun equals(other: Any?): Boolean = this === other
                    override fun hashCode(): Int = 1
                    override fun toString(): String = "Derived"
                    private fun helper() {
                        fun localFn() = Unit
                        val obj = object : Contract {
                            override fun run() = Unit
                        }
                        try {
                            localFn()
                            obj.run()
                        } catch (ignored: Exception) {
                        }
                    }
                }

                internal inline fun String.extInline(): Int = length
                suspend fun asyncWork() = Unit
                fun main(args: Array<String>) = Unit
            """.trimIndent()
        )
        val session = compiled.session
        val classes = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file)
            .associateBy { it.name.asString() }
        val functions = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
            .groupBy { it.name.asString() }
        val properties = FirTestHarness.collectDescendants<FirProperty>(compiled.file)
            .associateBy { it.name.asString() }

        assertThat(classes.getValue("Marker").isAnnotationClass).isTrue()
        assertThat(classes.getValue("Contract").isInterface).isTrue()
        assertThat(classes.getValue("Hierarchy").isSealed).isTrue()
        assertThat(classes.getValue("Leaf").isData).isTrue()
        assertThat(classes.getValue("Companion").isCompanion).isTrue()
        assertThat(classes.getValue("Companion").isObject).isTrue()
        assertThat(classes.getValue("Color").isEnumClass).isTrue()
        assertThat(classes.getValue("Singleton").isObject).isTrue()
        assertThat(classes.getValue("Base").isOpen).isTrue()
        assertThat(classes.getValue("Inner").isInner).isTrue()
        assertThat(classes.getValue("Derived").isFinal).isTrue()
        assertThat(classes.getValue("Derived").isTopLevel).isTrue()
        assertThat(classes.getValue("Derived").isPublic).isTrue()
        assertThat(classes.getValue("Derived").isPublicApi(LanguageVersionSettingsImpl.DEFAULT)).isTrue()
        assertThat(classes.getValue("Derived").hasAnnotation("demo.Marker", session)).isTrue()
        assertThat(classes.getValue("Derived").annotationsWithFqNames(session).map { it.second })
            .containsExactly("demo.Marker")

        val enumEntry = FirTestHarness.collectDescendants<FirEnumEntry>(compiled.file).single()
        assertThat(enumEntry.isEnumEntry).isTrue()

        val anonObject = FirTestHarness.collectDescendants<FirAnonymousObject>(compiled.file).single()
        assertThat(anonObject.isAnonymousObject).isTrue()

        val contractRun = functions.getValue("run").first { it.isAbstract }
        assertThat(contractRun.hasBody).isFalse()

        val derivedGreet = functions.getValue("greet").single { it.isOverride }
        assertThat(derivedGreet.isOverride).isTrue()
        val baseGreet = functions.getValue("greet").single { !it.isOverride }
        assertThat(baseGreet.isProtected).isTrue()
        assertThat(baseGreet.isOpen).isTrue()

        assertThat(functions.getValue("equals").single().isEqualsFunction).isTrue()
        assertThat(functions.getValue("hashCode").single().isHashCodeFunction).isTrue()
        assertThat(functions.getValue("toString").single().isToStringFunction).isTrue()
        assertThat(functions.getValue("main").single().isMainFunction).isTrue()

        val helper = functions.getValue("helper").single()
        assertThat(helper.isPrivate).isTrue()
        assertThat(helper.isPublicApi(LanguageVersionSettingsImpl.DEFAULT)).isFalse()

        val localFn = functions.getValue("localFn").single()
        assertThat(localFn.isLocal).isTrue()
        assertThat(localFn.isTopLevel).isFalse()

        val extInline = functions.getValue("extInline").single()
        assertThat(extInline.isInternal).isTrue()
        assertThat(extInline.isInline).isTrue()
        assertThat(extInline.isExtension).isTrue()
        assertThat(extInline.isTopLevel).isTrue()

        assertThat(functions.getValue("asyncWork").single().isSuspend).isTrue()

        assertThat(properties.getValue("CONST_VAL").isConst).isTrue()
        assertThat(properties.getValue("CONST_VAL").isConstantValue).isTrue()
        assertThat(properties.getValue("lateProp").isLateInit).isTrue()
        assertThat(properties.getValue("delegated").isPropertyWithDelegate).isTrue()
        assertThat(properties.getValue("constantLiteral").isConstantValue).isTrue()

        val catchClause = FirTestHarness.collectDescendants<FirCatch>(compiled.file).single()
        assertThat(catchClause.isAllowedExceptionName(Regex("ignored"))).isTrue()
        assertThat(catchClause.isAllowedExceptionName(Regex("expected"))).isFalse()
    }
}
