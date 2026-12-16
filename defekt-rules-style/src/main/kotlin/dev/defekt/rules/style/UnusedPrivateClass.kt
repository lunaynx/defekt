package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isEnumEntry
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPrivate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirImport
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirResolvedImport
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.references.FirResolvedCallableReference
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirEnumEntrySymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirResolvedTypeRef
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * Reports unused private classes. If private classes are unused they should be removed. Otherwise, this dead code
 * can lead to confusion and potential bugs.
 */
@ActiveByDefault(since = "1.2.0")
@Alias("unused")
class UnusedPrivateClass(config: Config) : Rule(config, "Private class is unused and should be removed.") {

    override fun visit(root: FirFile) {
        val visitor = UnusedClassVisitor(session)
        root.accept(visitor)

        for (klass in visitor.getUnusedClasses()) {
            report(
                Finding(
                    Entity.from(klass, fileContext),
                    "Private class ${klass.name.asString()} is unused.",
                ),
            )
        }
    }

    private class UnusedClassVisitor(private val session: FirSession) : FirVisitorVoid() {

        private val privateClasses = linkedSetOf<FirRegularClass>()
        private val usedClassIds = mutableSetOf<ClassId>()
        private val importedFqNames = mutableSetOf<FqName>()

        fun getUnusedClasses(): List<FirRegularClass> =
            privateClasses.filterNot { it.isUsed() }

        private fun FirRegularClass.isUsed(): Boolean {
            val id = symbol.classId
            if (id in usedClassIds) return true
            val classSegments = id.asSingleFqName().pathSegments()
            if (classSegments.isEmpty()) return false
            return importedFqNames.any { importedFqName ->
                val importSegments = importedFqName.pathSegments()
                importSegments.size >= classSegments.size &&
                    classSegments.indices.all { index -> importSegments[index] == classSegments[index] }
            }
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitRegularClass(regularClass: FirRegularClass) {
            if (
                regularClass.source?.kind == KtRealSourceElementKind &&
                regularClass.isPrivate &&
                !regularClass.isObject &&
                !regularClass.isEnumEntry
            ) {
                val _ = privateClasses.add(regularClass)
            }
            regularClass.acceptChildren(this)
        }

        override fun visitImport(import: FirImport) {
            import.importedFqName?.let { importedFqNames.add(it) }
            import.acceptChildren(this)
        }

        override fun visitResolvedImport(resolvedImport: FirResolvedImport) {
            resolvedImport.importedFqName?.let { importedFqNames.add(it) }
            resolvedImport.acceptChildren(this)
        }

        override fun visitAnnotation(annotation: FirAnnotation) {
            annotation.toAnnotationClassIdSafe(session)?.let { usedClassIds.add(it) }
            annotation.acceptChildren(this)
        }

        override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
            annotationCall.toAnnotationClassIdSafe(session)?.let { usedClassIds.add(it) }
            annotationCall.acceptChildren(this)
        }

        override fun visitResolvedTypeRef(resolvedTypeRef: FirResolvedTypeRef) {
            if (resolvedTypeRef.source?.kind == KtRealSourceElementKind) {
                registerType(resolvedTypeRef.coneType)
            }
            resolvedTypeRef.acceptChildren(this)
        }

        override fun visitResolvedQualifier(resolvedQualifier: FirResolvedQualifier) {
            if (resolvedQualifier.source?.kind == KtRealSourceElementKind) {
                resolvedQualifier.qualifierSymbol?.classId?.let { usedClassIds.add(it) }
                resolvedQualifier.accessedObjectSymbol?.classId?.let { usedClassIds.add(it) }
            }
            resolvedQualifier.acceptChildren(this)
        }

        override fun visitResolvedCallableReference(resolvedCallableReference: FirResolvedCallableReference) {
            handleResolvedReference(resolvedCallableReference, requireRealSource = false)
            resolvedCallableReference.acceptChildren(this)
        }

        override fun visitResolvedNamedReference(resolvedNamedReference: FirResolvedNamedReference) {
            handleResolvedReference(resolvedNamedReference, requireRealSource = true)
            resolvedNamedReference.acceptChildren(this)
        }

        private fun handleResolvedReference(
            resolvedNamedReference: FirResolvedNamedReference,
            requireRealSource: Boolean,
        ) {
            if (requireRealSource && resolvedNamedReference.source?.kind != KtRealSourceElementKind) return
            when (val symbol = resolvedNamedReference.resolvedSymbol) {
                is FirConstructorSymbol -> {
                    symbol.callableId.classId?.let { usedClassIds.add(it) }
                }

                is FirEnumEntrySymbol -> {
                    symbol.callableId.classId?.let { usedClassIds.add(it) }
                }

                is FirClassLikeSymbol<*> -> {
                    val _ = usedClassIds.add(symbol.classId)
                }

                else -> Unit
            }
        }

        private fun registerType(type: ConeKotlinType) {
            type.classId?.let { usedClassIds.add(it) }
            for (projection in type.typeArguments) {
                projection.type?.let(::registerType)
            }
        }
    }
}
