package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isPrivate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirTypeAlias

/**
 * "If a Kotlin file contains a single non-private class (potentially with related top-level declarations),
 * its name should be the same as the name of the class, with the .kt extension appended.
 * If a file contains multiple classes, or only top-level declarations,
 * choose a name describing what the file contains, and name the file accordingly.
 * Use camel humps with an uppercase first letter (e.g. ProcessDeclarations.kt).
 *
 * The name of the file should describe what the code in the file does.
 * Therefore, you should avoid using meaningless words such as "Util" in file names." - Official Kotlin Style Guide
 *
 * More information at: https://kotlinlang.org/docs/coding-conventions.html
 *
 * <noncompliant>
 *
 * class Foo // FooUtils.kt
 *
 * fun Bar.toFoo(): Foo = ...
 * fun Foo.toBar(): Bar = ...
 *
 * </noncompliant>
 *
 * <compliant>
 *
 * class Foo { // Foo.kt
 *     fun stuff() = 42
 * }
 *
 * fun Bar.toFoo(): Foo = ...
 *
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class MatchingDeclarationName(config: Config) :
    Rule(
        config,
        "If a source file contains only a single non-private top-level class or object, " +
            "the file name should reflect the case-sensitive name plus the .kt extension.",
    ) {

    @Configuration("name should only be checked if the file starts with a class or object")
    private val mustBeFirst: Boolean by config(true)

    @Configuration("kotlin multiplatform targets, used to allow file names like `MyClass.jvm.kt`")
    private val multiplatformTargets: List<String> by config(COMMON_KOTLIN_KMP_PLATFORM_TARGET_SUFFIXES)

    // read top-level declarations directly in source order without generated members
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitFile(file: FirFile) {
        val topLevelDeclarations = file.declarations.filter { it.source?.kind is KtRealSourceElementKind }
        val declarations = topLevelDeclarations
            .asSequence()
            .filterIsInstance<FirRegularClass>()
            .filterNot { it.isPrivate }
            .toList()

        fun matchesFirstClassOrObjectCondition(): Boolean =
            !mustBeFirst || (mustBeFirst && declarations.first() === topLevelDeclarations.first())

        fun hasNoMatchingTypeAlias(filename: String): Boolean =
            topLevelDeclarations.filterIsInstance<FirTypeAlias>().all { it.name.asString() != filename }

        if (declarations.size == 1 && matchesFirstClassOrObjectCondition()) {
            val declaration = declarations.first()
            val declarationName = declaration.name.asString()
            val filename = fileContext.path.fileName.toString().fileNameWithoutSuffix(multiplatformTargets)
            if (declarationName != filename && hasNoMatchingTypeAlias(filename)) {
                val entity = Entity.atName(declaration, fileContext)
                report(
                    Finding(
                        Entity(entity.signature, entity.location, entity.source, file),
                        "The file name '$filename' " +
                            "does not match the name of the single top-level declaration '$declarationName'.",
                    ),
                )
            }
        }
    }

    companion object {
        private val COMMON_KOTLIN_KMP_PLATFORM_TARGET_SUFFIXES = listOf(
            "ios",
            "android",
            "js",
            "jvm",
            "native",
            "iosArm64",
            "iosX64",
            "macosX64",
            "mingwX64",
            "linuxX64",
        )
    }
}

/**
 * Removes kotlin specific file name suffixes, e.g. .kt.
 * Note, will not remove other possible/known file suffixes like '.java'.
 */
internal fun String.fileNameWithoutSuffix(multiplatformTargetSuffixes: List<String> = emptyList()): String {
    val suffixesToRemove = multiplatformTargetSuffixes.map { platform -> ".$platform.kt" } + listOf(".kt", ".kts")
    for (suffix in suffixesToRemove) {
        if (endsWith(suffix)) {
            return removeSuffix(suffix)
        }
    }
    return this
}
