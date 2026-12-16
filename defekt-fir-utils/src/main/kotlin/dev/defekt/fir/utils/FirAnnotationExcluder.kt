package dev.defekt.fir.utils

import org.jetbrains.kotlin.fir.FirAnnotationContainer
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.types.FirUserTypeRef
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId

/**
 * Matches FIR annotations on declarations, files (`@file:`), and enclosing scopes against exclusion [Regex] patterns.
 *
 * Each resolved annotation matches against its full FQN (`pkg.Outer.Inner`) as well as every trailing relative
 * class-name suffix (`Inner`, `Outer.Inner`), without leaking package segments into suffix matches.
 */
class FirAnnotationExcluder(
    private val session: FirSession,
    private val excludes: List<Regex>,
) {

    /**
     * Returns `true` if any annotation in [annotations] matches an exclusion pattern.
     */
    fun shouldExclude(annotations: List<FirAnnotation>): Boolean {
        if (excludes.isEmpty() || annotations.isEmpty()) return false
        return annotations.any(::isExcluded)
    }

    /**
     * Returns `true` if any annotation on [container] matches an exclusion pattern.
     */
    fun shouldExclude(container: FirAnnotationContainer): Boolean =
        shouldExclude(container.annotations)

    /**
     * Returns `true` if [element], any of its enclosing [FirAnnotationContainer]s in [file] (or [enclosingDeclarations]),
     * or [file] itself (`@file:` annotations) carries a matching annotation.
     */
    fun shouldExclude(
        element: FirElement,
        file: FirFile,
        enclosingDeclarations: List<FirDeclaration> = emptyList(),
    ): Boolean {
        if (excludes.isEmpty()) return false
        if (shouldExclude(file.annotations)) return true
        if (element is FirAnnotationContainer && shouldExclude(element.annotations)) return true
        if (enclosingDeclarations.any { shouldExclude(it.annotations) }) return true
        if (element === file) return false
        val ancestors = findEnclosingElements(file, element)
        return ancestors.any { it is FirAnnotationContainer && shouldExclude(it.annotations) }
    }

    private fun isExcluded(annotation: FirAnnotation): Boolean {
        val candidateNames = resolveCandidateNames(annotation)
        return candidateNames.any { name -> excludes.any { regex -> regex.matches(name) } }
    }

    private fun resolveCandidateNames(annotation: FirAnnotation): List<String> {
        val classId = annotation.toAnnotationClassIdSafe(session)
            ?: annotation.annotationTypeRef.coneTypeOrNull?.classId
        if (classId != null) {
            return candidateNamesForClassId(classId)
        }
        val userTypeRef = annotation.annotationTypeRef as? FirUserTypeRef ?: return emptyList()
        val rawQualified = userTypeRef.qualifier.joinToString(".") { it.name.asString() }
        if (rawQualified.isEmpty()) return emptyList()
        return buildList {
            add(rawQualified)
            val suffixSegments = rawQualified.split('.').dropWhile { it.firstOrNull()?.isLowerCase() == true }
            addSuffixCombinations(suffixSegments)
        }.distinct()
    }

    private fun candidateNamesForClassId(classId: ClassId): List<String> {
        val fqName = classId.asFqNameString()
        val relativeSegments = classId.relativeClassName.asString().split('.')
        return buildList {
            add(fqName)
            addSuffixCombinations(relativeSegments)
        }.distinct()
    }

    private fun MutableList<String>.addSuffixCombinations(segments: List<String>) {
        var acc = ""
        for (segment in segments.asReversed()) {
            acc = if (acc.isEmpty()) segment else "$segment.$acc"
            add(acc)
        }
    }

    companion object {

        /**
         * Creates a [FirAnnotationExcluder] from glob patterns (converted with [fullyQualifiedNameGlobToRegex]).
         */
        fun fromPatterns(session: FirSession, patterns: Collection<String>): FirAnnotationExcluder =
            FirAnnotationExcluder(session, patterns.map(String::fullyQualifiedNameGlobToRegex))
    }
}

/**
 * Walks [root] and returns the chain of enclosing [FirElement]s from [root] up to and including [target] (matched by
 * identity), or an empty list if [target] is not inside [root].
 */
fun findEnclosingElements(root: FirElement, target: FirElement): List<FirElement> {
    val stack = ArrayDeque<FirElement>()
    var foundPath: List<FirElement>? = null

    val visitor = object : FirVisitorVoid() {
        override fun visitElement(element: FirElement) {
            if (foundPath != null) return
            stack.addLast(element)
            if (element === target) {
                foundPath = stack.toList()
                return
            }
            element.acceptChildren(this)
            stack.removeLast()
        }
    }

    root.accept(visitor)
    return foundPath.orEmpty()
}
