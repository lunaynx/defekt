package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.hasAnnotation
import dev.defekt.fir.utils.isLocal
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.config.LanguageFeature
import org.jetbrains.kotlin.descriptors.annotations.AnnotationUseSiteTarget
import org.jetbrains.kotlin.descriptors.annotations.KotlinTarget
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.analysis.checkers.getAllowedAnnotationTargets
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.declarations.utils.hasBackingField
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name

/**
 * Suggests using the `all` use-site target when the same annotation is manually applied to every
 * applicable target of a property.
 *
 * <noncompliant>
 * @@Target(
 *     AnnotationTarget.VALUE_PARAMETER,
 *     AnnotationTarget.PROPERTY,
 *     AnnotationTarget.FIELD,
 *     AnnotationTarget.PROPERTY_GETTER,
 * )
 * annotation class Marker
 *
 * class Example(
 *     @@param:Marker
 *     @@property:Marker
 *     @@field:Marker
 *     @@get:Marker
 *     val value: String,
 * )
 * </noncompliant>
 *
 * <compliant>
 * @@Target(
 *     AnnotationTarget.VALUE_PARAMETER,
 *     AnnotationTarget.PROPERTY,
 *     AnnotationTarget.FIELD,
 *     AnnotationTarget.PROPERTY_GETTER,
 * )
 * annotation class Marker
 *
 * class Example(
 *     @@all:Marker val value: String,
 * )
 * </compliant>
 */
class CollapseAnnotationUseSiteTargets(config: Config) :
    Rule(
        config,
        "Use the `all` use-site target instead of listing every applicable property target.",
    ) {

    private val enclosingClasses: ArrayDeque<FirRegularClass> = ArrayDeque()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = enclosingClasses.removeLast()
        }
    }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)
        if (!languageVersionSettings.supportsFeature(LanguageFeature.AnnotationAllUseSiteTarget)) return
        if (property.isLocal) return
        if (property.delegate != null) return
        if (isInJvmRecord()) return

        val isConstructorParameter = property.source?.kind == KtFakeSourceElementKind.PropertyFromParameter
        val matchingParameter = if (isConstructorParameter) {
            findPrimaryConstructorParameter(property.name)
        } else {
            null
        }

        val modifierRange = declarationModifierRange(property, matchingParameter) ?: return
        val collectedAnnotations = collectAnnotations(property, matchingParameter, modifierRange)
        val resolved = collectedAnnotations.mapNotNull { resolveAnnotation(it) }

        resolved.groupBy { AnnotationKey(it.classId, it.arguments) }.values.forEach { group ->
            val applicableTargets = group.first().annotationSymbol.getAllowedAnnotationTargets(session)
            val propagatedTargets = propagatedTargets(
                applicableTargets = applicableTargets,
                property = property,
                isConstructorParameter = isConstructorParameter,
            )
            val explicitTargets = group.mapNotNull { it.useSiteTarget }.toSet()
            if (
                propagatedTargets.size > 1 &&
                explicitTargets.size == group.size &&
                explicitTargets == propagatedTargets
            ) {
                val first = group.first()
                val annotationName = first.classId.shortClassName.asString()
                report(
                    Finding(
                        entity = Entity.from(first.source, fileContext),
                        message = "Annotation `$annotationName` manually targets every applicable property site. " +
                            "Replace these annotations with `@all:$annotationName`.",
                    ),
                )
            }
        }
    }

    // inspecting direct declarations of a source class in the current file to find its primary constructor
    @OptIn(DirectDeclarationsAccess::class)
    private fun findPrimaryConstructorParameter(name: Name): FirValueParameter? {
        val currentClass = enclosingClasses.lastOrNull() ?: return null
        val primaryConstructor = currentClass.declarations
            .filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary }
            ?: return null
        return primaryConstructor.valueParameters.firstOrNull { it.name == name }
    }

    private fun declarationModifierRange(
        property: FirProperty,
        parameter: FirValueParameter?,
    ): IntRange? {
        val tree = lightTree ?: return null
        val declNode = parameter?.source?.lighterASTNode ?: property.source?.lighterASTNode ?: return null
        val modifierList = tree.firstChildOfType(declNode, KtNodeTypes.MODIFIER_LIST) ?: return null
        return tree.startOffset(modifierList)..tree.endOffset(modifierList)
    }

    private fun collectAnnotations(
        property: FirProperty,
        parameter: FirValueParameter?,
        modifierRange: IntRange,
    ): List<FirAnnotation> {
        val allAnnotations = buildList {
            addAll(property.annotations)
            property.backingField?.let { addAll(it.annotations) }
            property.getter?.let { addAll(it.annotations) }
            property.setter?.let { setter ->
                addAll(setter.annotations)
                setter.valueParameters.firstOrNull()?.let { addAll(it.annotations) }
            }
            parameter?.let { addAll(it.annotations) }
        }
        val byOffset = linkedMapOf<Int, FirAnnotation>()
        for (annotation in allAnnotations) {
            val source = annotation.source ?: continue
            if (source.startOffset !in modifierRange) continue
            val _ = byOffset.putIfAbsent(source.startOffset, annotation)
        }
        return byOffset.entries.sortedBy { it.key }.map { it.value }
    }

    private fun resolveAnnotation(annotation: FirAnnotation): ResolvedAnnotation? {
        val source = annotation.source ?: return null
        val classId = annotation.toAnnotationClassIdSafe(session)
            ?: annotation.annotationTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId
            ?: return null
        val annotationSymbol = session.symbolProvider.getClassLikeSymbolByClassId(classId) ?: return null
        val arguments = lightTree?.let { extractArgumentListText(it, source.lighterASTNode) }.orEmpty()
        return ResolvedAnnotation(
            source = source,
            annotationSymbol = annotationSymbol,
            classId = classId,
            arguments = arguments,
            useSiteTarget = annotation.useSiteTarget,
        )
    }

    private fun extractArgumentListText(tree: LightTreeContext, annotationNode: LighterASTNode): String {
        val argList = tree.firstChildOfType(annotationNode, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return ""
        return tree.textOf(argList)
    }

    private fun propagatedTargets(
        applicableTargets: Set<KotlinTarget>,
        property: FirProperty,
        isConstructorParameter: Boolean,
    ): Set<AnnotationUseSiteTarget> =
        buildSet {
            if (KotlinTarget.PROPERTY in applicableTargets) add(AnnotationUseSiteTarget.PROPERTY)
            if (KotlinTarget.FIELD in applicableTargets && property.hasBackingField) {
                add(AnnotationUseSiteTarget.FIELD)
            }
            if (KotlinTarget.PROPERTY_GETTER in applicableTargets) {
                add(AnnotationUseSiteTarget.PROPERTY_GETTER)
            }
            if (KotlinTarget.VALUE_PARAMETER in applicableTargets && isConstructorParameter) {
                add(AnnotationUseSiteTarget.CONSTRUCTOR_PARAMETER)
            }
            if (KotlinTarget.VALUE_PARAMETER in applicableTargets && property.isVar) {
                add(AnnotationUseSiteTarget.SETTER_PARAMETER)
            }
        }

    private fun isInJvmRecord(): Boolean =
        enclosingClasses.lastOrNull()?.hasAnnotation(JVM_RECORD_FQ_NAME, session) == true

    private data class AnnotationKey(val classId: ClassId, val arguments: String)

    private data class ResolvedAnnotation(
        val source: KtSourceElement,
        val annotationSymbol: FirClassLikeSymbol<*>,
        val classId: ClassId,
        val arguments: String,
        val useSiteTarget: AnnotationUseSiteTarget?,
    )

    private companion object {
        const val JVM_RECORD_FQ_NAME = "kotlin.jvm.JvmRecord"
    }
}
