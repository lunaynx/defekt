package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.ValueWithReason
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.analysis.checkers.unwrapVarargValue
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirClassReferenceExpression
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.ClassId

/**
 * This rule allows to set a list of forbidden opt-ins. This can be used to avoid opting into an api by accident.
 * By default, the list of forbidden opt-ins is empty.
 */
class ForbiddenOptIn(config: Config) :
    Rule(
        config,
        "Using this opt-in is forbidden.",
    ) {

    @Configuration(
        "List of marker classes that are forbidden to be used.",
    )
    private val markerClasses: Map<String, ValueWithReason> by config(valuesWithReason()) { list ->
        list.associateBy { it.value }
    }

    private val reportedOffsets: MutableSet<Int> = mutableSetOf()

    override fun preVisit(root: FirFile) {
        reportedOffsets.clear()
    }

    override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
        checkOptIn(annotationCall)
        super.visitAnnotationCall(annotationCall)
    }

    override fun visitAnnotation(annotation: FirAnnotation) {
        checkOptIn(annotation)
        super.visitAnnotation(annotation)
    }

    private fun checkOptIn(annotation: FirAnnotation) {
        if (markerClasses.isEmpty()) return
        val source = annotation.source ?: return
        if (source.kind !is KtRealSourceElementKind) return
        if (annotation.toAnnotationClassIdSafe(session) != optInClassId) return
        if (!reportedOffsets.add(source.startOffset)) return

        val usedOptIn = annotation.argumentMapping.mapping.values
            .flatMap { it.unwrapVarargValue() }
            .mapNotNull { arg ->
                val classCall = arg as? FirGetClassCall ?: return@mapNotNull null
                when (val argument = classCall.argument) {
                    is FirResolvedQualifier -> argument.relativeClassFqName?.shortName()?.asString()
                    is FirClassReferenceExpression ->
                        argument.classTypeRef.coneTypeOrNull?.classId?.shortClassName?.asString()
                    else -> null
                }
            }
            .toSet()

        val forbidden = usedOptIn.intersect(markerClasses.keys)
        forbidden.forEach { forbiddenOptIn ->
            val reason = markerClasses[forbiddenOptIn]?.reason
            val message = if (reason != null) {
                "The opt-in `$forbiddenOptIn` has been forbidden: $reason"
            } else {
                "The opt-in `$forbiddenOptIn` has been forbidden in the detekt config."
            }
            report(Finding(Entity.from(annotation, fileContext), message))
        }
    }

    companion object {
        private val optInClassId: ClassId = ClassId.fromString("kotlin/OptIn")
    }
}
