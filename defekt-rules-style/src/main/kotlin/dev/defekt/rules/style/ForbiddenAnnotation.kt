package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.ValueWithReason
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId

/**
 * This rule allows to set a list of forbidden annotations. This can be used to discourage the use
 * of language annotations which do not require explicit import.
 *
 * <noncompliant>
 * @@SuppressWarnings("unused")
 * class SomeClass()
 * </noncompliant>
 *
 * <compliant>
 * @@Suppress("unused")
 * class SomeClass()
 * </compliant>
 */
class ForbiddenAnnotation(config: Config) :
    Rule(
        config,
        "Avoid using this annotation.",
    ) {

    @Configuration(
        "List of fully qualified annotation classes which are forbidden.",
    )
    private val annotations: Map<String, ValueWithReason> by config(
        valuesWithReason(
            "java.lang.SuppressWarnings" to "it is a java annotation. Use `Suppress` instead.",
            "java.lang.Deprecated" to "it is a java annotation. Use `kotlin.Deprecated` instead.",
            "java.lang.annotation.Documented" to "it is a java annotation. " +
                "Use `kotlin.annotation.MustBeDocumented` instead.",
            "java.lang.annotation.Target" to "it is a java annotation. Use `kotlin.annotation.Target` instead.",
            "java.lang.annotation.Retention" to "it is a java annotation. Use `kotlin.annotation.Retention` instead.",
            "java.lang.annotation.Repeatable" to "it is a java annotation. Use `kotlin.annotation.Repeatable` instead.",
        ),
    ) { list ->
        list.associateBy { it.value }
    }

    private val reportedOffsets: MutableSet<Int> = mutableSetOf()

    override fun preVisit(root: FirFile) {
        reportedOffsets.clear()
    }

    override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
        checkAnnotation(annotationCall)
        super.visitAnnotationCall(annotationCall)
        annotationCall.argumentMapping.mapping.values.forEach { it.accept(this) }
    }

    override fun visitAnnotation(annotation: FirAnnotation) {
        checkAnnotation(annotation)
        super.visitAnnotation(annotation)
        annotation.argumentMapping.mapping.values.forEach { it.accept(this) }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        val source = functionCall.source
        if (source != null && source.kind is KtRealSourceElementKind) {
            val classId = functionCall.resolvedType.fullyExpandedType(session).classId
            if (classId != null) {
                val typeEndOffset = functionCall.calleeReference.source?.endOffset
                    ?.takeIf { it >= source.startOffset && it <= source.endOffset }
                    ?: source.endOffset
                reportIfForbidden(functionCall, source.startOffset, typeEndOffset, classId)
            }
        }
        super.visitFunctionCall(functionCall)
    }

    private fun checkAnnotation(annotation: FirAnnotation) {
        val source = annotation.source ?: return
        if (source.startOffset >= source.endOffset) return
        val classId = annotation.toAnnotationClassIdSafe(session)
            ?: annotation.annotationTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId
            ?: return
        val typeEndOffset = annotation.annotationTypeRef.source?.endOffset
            ?.takeIf { it >= source.startOffset && it <= source.endOffset }
            ?: (annotation as? FirAnnotationCall)?.calleeReference?.source?.endOffset
                ?.takeIf { it >= source.startOffset && it <= source.endOffset }
            ?: source.endOffset
        reportIfForbidden(annotation, source.startOffset, typeEndOffset, classId)
    }

    private fun reportIfForbidden(element: FirElement, startOffset: Int, endOffset: Int, classId: ClassId) {
        val forbidden = annotations[classId.asSingleFqName().asString()] ?: return
        if (!reportedOffsets.add(startOffset)) return

        val message = if (forbidden.reason != null) {
            "The annotation `${forbidden.value}` has been forbidden: ${forbidden.reason}"
        } else {
            "The annotation `${forbidden.value}` has been forbidden in the detekt config."
        }

        val source = element.source ?: return
        val location = fileContext.locationOf(startOffset, endOffset)
        val entity = Entity(
            signature = fileContext.signatureOf(source),
            location = location,
            source = source,
            element = element,
        )
        report(Finding(entity, message))
    }
}
