package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.junit.jupiter.api.Test

class FirTypeUtilsSpec {

    @Test
    fun `detects standard kotlin, collection, exception, function, nullable, and coroutine types`() {
        val coroutineStubs = """
            package kotlinx.coroutines
            interface CoroutineScope
            interface Job
            interface Deferred<out T> : Job
        """.trimIndent()
        val flowStub = """
            package kotlinx.coroutines.flow
            interface Flow<out T>
        """.trimIndent()

        val compiled = FirTestHarness.compile(
            code = """
                import kotlinx.coroutines.CoroutineScope
                import kotlinx.coroutines.Deferred
                import kotlinx.coroutines.Job
                import kotlinx.coroutines.flow.Flow

                open class Base
                class Child : Base()
                class MyException : IllegalStateException()
                class MyError : AssertionError()

                val pUnit: Unit = Unit
                val pNothing: Nothing get() = error("boom")
                val pAny: Any = 1
                val pStr: String = "hi"
                val pNullableStr: String? = null
                val pPlatform = System.getProperty("user.dir")
                val pBool: Boolean = true
                val pChar: Char = 'a'
                val pInt: Int = 42
                val pDouble: Double = 3.14
                val pArr: IntArray = intArrayOf(1)
                val pGenericArr: Array<String> = arrayOf("a")
                val pList: List<Int> = listOf(1)
                val pMutList: MutableList<Int> = mutableListOf(1)
                val pSeq: Sequence<Int> = emptySequence()
                val pMap: Map<String, Int> = emptyMap()
                val pFun: (Int) -> String = { it.toString() }
                val pSuspendFun: suspend (Int) -> String = { it.toString() }
                val pThrowable: Throwable = Throwable()
                val pException: MyException = MyException()
                val pError: MyError = MyError()
                val pChild: Child = Child()
                lateinit var pScope: CoroutineScope
                lateinit var pJob: Job
                lateinit var pDeferred: Deferred<Int>
                lateinit var pFlow: Flow<String>
            """.trimIndent(),
            additionalFiles = listOf(coroutineStubs, flowStub),
        )
        val session = compiled.session
        val props = FirTestHarness.collectDescendants<FirProperty>(compiled.file)
            .associateBy({ it.name.asString() }, { it.returnTypeRef.coneType })

        assertThat(props.getValue("pUnit").isUnit(session)).isTrue()
        assertThat(props.getValue("pNothing").isNothing(session)).isTrue()
        assertThat(props.getValue("pAny").isAny(session)).isTrue()
        assertThat(props.getValue("pStr").isString(session)).isTrue()
        assertThat(props.getValue("pStr").fqName).isEqualTo("kotlin.String")
        assertThat(props.getValue("pStr").isNullable(session)).isFalse()

        val nullableStr = props.getValue("pNullableStr")
        assertThat(nullableStr.isNullable(session)).isTrue()
        assertThat(nullableStr.isMarkedNullable).isTrue()
        assertThat(nullableStr.isString(session)).isFalse()

        val platform = props.getValue("pPlatform")
        assertThat(platform.isFlexible).isTrue()
        assertThat(platform.hasFlexibleNullability).isTrue()
        assertThat(platform.isNullable(session)).isTrue()
        assertThat(platform.unwrappedType.fqName).isEqualTo("kotlin.String")

        assertThat(props.getValue("pBool").isBoolean(session)).isTrue()
        assertThat(props.getValue("pBool").isPrimitive(session)).isTrue()
        assertThat(props.getValue("pBool").isPrimitiveNumber(session)).isFalse()

        assertThat(props.getValue("pChar").isChar(session)).isTrue()
        assertThat(props.getValue("pChar").isPrimitive(session)).isTrue()
        assertThat(props.getValue("pChar").isPrimitiveNumber(session)).isFalse()

        assertThat(props.getValue("pInt").isPrimitiveNumber(session)).isTrue()
        assertThat(props.getValue("pDouble").isPrimitiveNumber(session)).isTrue()
        assertThat(props.getValue("pArr").isArrayOrPrimitiveArray(session)).isTrue()
        assertThat(props.getValue("pGenericArr").isArrayOrPrimitiveArray(session)).isTrue()
        assertThat(props.getValue("pGenericArr").typeArgumentList()).hasSize(1)

        assertThat(props.getValue("pList").isCollection(session)).isTrue()
        assertThat(props.getValue("pList").isIterable(session)).isTrue()
        assertThat(props.getValue("pList").isMutableCollection(session)).isFalse()
        assertThat(props.getValue("pMutList").isMutableCollection(session)).isTrue()
        assertThat(props.getValue("pMutList").isCollection(session)).isTrue()
        assertThat(props.getValue("pSeq").isSequence(session)).isTrue()
        assertThat(props.getValue("pMap").isMap(session)).isTrue()

        assertThat(props.getValue("pFun").isFunctionType(session)).isTrue()
        assertThat(props.getValue("pFun").isSuspendFunctionType(session)).isFalse()
        assertThat(props.getValue("pSuspendFun").isFunctionType(session)).isTrue()
        assertThat(props.getValue("pSuspendFun").isSuspendFunctionType(session)).isTrue()

        assertThat(props.getValue("pThrowable").isThrowable(session)).isTrue()
        assertThat(props.getValue("pException").isThrowable(session)).isTrue()
        assertThat(props.getValue("pException").isException(session)).isTrue()
        assertThat(props.getValue("pException").isError(session)).isFalse()
        assertThat(props.getValue("pError").isError(session)).isTrue()
        assertThat(props.getValue("pError").isThrowable(session)).isTrue()

        val baseClassId = ClassId(FqName.ROOT, Name.identifier("Base"))
        assertThat(props.getValue("pChild").isSubtypeOf(baseClassId, session)).isTrue()
        assertThat(props.getValue("pStr").isSubtypeOf(baseClassId, session)).isFalse()

        assertThat(props.getValue("pScope").isCoroutineScope(session)).isTrue()
        assertThat(props.getValue("pJob").isJob(session)).isTrue()
        assertThat(props.getValue("pDeferred").isDeferred(session)).isTrue()
        assertThat(props.getValue("pDeferred").isJob(session)).isTrue()
        assertThat(props.getValue("pFlow").isFlow(session)).isTrue()
    }
}
