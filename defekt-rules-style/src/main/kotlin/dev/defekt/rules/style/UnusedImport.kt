package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.allKDocs
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirPackageDirective
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirImport
import org.jetbrains.kotlin.fir.declarations.FirResolvedImport
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirErrorAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirErrorResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.references.FirErrorNamedReference
import org.jetbrains.kotlin.fir.references.FirNamedReference
import org.jetbrains.kotlin.fir.references.FirResolvedCallableReference
import org.jetbrains.kotlin.fir.references.FirResolvedErrorReference
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.scopes.impl.declaredMemberScope
import org.jetbrains.kotlin.fir.scopes.processClassifiersByName
import org.jetbrains.kotlin.fir.symbols.FirBasedSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirErrorTypeRef
import org.jetbrains.kotlin.fir.types.FirFunctionTypeRef
import org.jetbrains.kotlin.fir.types.FirResolvedTypeRef
import org.jetbrains.kotlin.fir.types.FirTypeProjectionWithVariance
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.FirUserTypeRef
import org.jetbrains.kotlin.fir.types.abbreviatedTypeOrSelf
import org.jetbrains.kotlin.fir.types.customAnnotations
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * This rule reports unused imports. Unused imports are dead code and should be removed.
 * Exempt from this rule are imports resulting from references to elements within KDoc and
 * from destructuring declarations (componentN imports).
 */
@ActiveByDefault(since = "2.0.0")
class UnusedImport(config: Config) :
    Rule(config, "Unused Imports are dead code and should be removed.") {

    @Configuration("Additional operators from libraries or tools, such as 'assign'(e.g. compiler plugins for Gradle).")
    private val additionalOperatorSet: List<String> by config(emptyList())

    override fun visit(root: FirFile) {
        val candidateImports = root.imports.filter { import ->
            if (import.isAllUnder) return@filter false
            val fqName = import.importedFqName ?: return@filter false
            val identifier = import.aliasName?.asString() ?: fqName.shortName().asString()
            !identifier.contains("*") &&
                identifier !in operatorSet &&
                identifier !in additionalOperatorSet &&
                !componentNRegex.matches(identifier)
        }
        if (candidateImports.isEmpty()) return

        val collector = ReferenceCollector(session, lightTree)
        root.accept(collector)
        collector.collectKDocs()

        val currentPackage = root.packageDirective.packageFqName
        for (import in candidateImports) {
            val fqName = import.importedFqName ?: continue
            if (isUnusedImport(import, fqName, currentPackage, collector)) {
                report(
                    Finding(
                        Entity.from(import, fileContext),
                        "The import '$fqName' is unused.",
                    ),
                )
            }
        }
    }

    private fun isUnusedImport(
        import: FirImport,
        fqName: FqName,
        currentPackage: FqName,
        collector: ReferenceCollector,
    ): Boolean {
        val alias = import.aliasName?.asString()
        if (alias != null) {
            return alias !in collector.referencedNames && alias !in collector.namedReferencesInKDoc
        }
        if (fqName.parent() == currentPackage) return true

        val identifier = fqName.shortName().asString()
        if (identifier in collector.namedReferencesInKDoc) return false
        if (fqName in collector.usedFqNames) return false
        if (fqName in collector.nestedOuterFqNames && identifier in collector.referencedNames) return false
        if (resolveImportTargetFqNames(import, fqName).any { it in collector.usedFqNames }) return false
        if (identifier in collector.unresolvedNames) return false
        return true
    }

    private fun resolveImportTargetFqNames(import: FirImport, fqName: FqName): Set<FqName> {
        val resolvedImport = import as? FirResolvedImport ?: return emptySet()
        val parentClassId = resolvedImport.resolvedParentClassId ?: return emptySet()
        val importedName = resolvedImport.importedName ?: return emptySet()
        val classSymbol = session.symbolProvider.getClassLikeSymbolByClassId(parentClassId) as? FirClassSymbol<*>
            ?: return emptySet()

        val targets = mutableSetOf<FqName>()
        val visited = mutableSetOf<ClassId>()
        val queue = ArrayDeque<FirClassSymbol<*>>()
        queue.addLast(classSymbol)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current.classId)) continue

            val scope = session.declaredMemberScope(current, memberRequiredPhase = null)
            scope.processFunctionsByName(importedName) { symbol ->
                val _ = targets.addAll(symbol.fqNamesForImport())
            }
            scope.processPropertiesByName(importedName) { symbol ->
                val _ = targets.addAll(symbol.fqNamesForImport())
            }
            scope.processClassifiersByName(importedName) { symbol ->
                val _ = targets.addAll(symbol.fqNamesForImport())
            }

            for (superType in current.resolvedSuperTypes) {
                val superClassId = superType.classId ?: continue
                val superSymbol = session.symbolProvider.getClassLikeSymbolByClassId(superClassId) as? FirClassSymbol<*>
                if (superSymbol != null && superSymbol.classId !in visited) {
                    queue.addLast(superSymbol)
                }
            }
        }
        val _ = targets.add(fqName)
        return targets
    }

    private class ReferenceCollector(
        private val session: FirSession,
        private val lightTree: LightTreeContext?,
    ) : FirVisitorVoid() {

        val usedFqNames: MutableSet<FqName> = mutableSetOf()
        val nestedOuterFqNames: MutableSet<FqName> = mutableSetOf()
        val referencedNames: MutableSet<String> = mutableSetOf()
        val unresolvedNames: MutableSet<String> = mutableSetOf()
        val namedReferencesInKDoc: MutableSet<String> = mutableSetOf()

        fun collectKDocs() {
            val tree = lightTree ?: return
            for ((_, kdoc) in tree.allKDocs()) {
                for (section in kdoc.sections) {
                    extractKDocBracketRefs(section.content)
                    for (tag in section.tags) {
                        if (tag.name in kdocBlockRefTags && tag.subjectName != null) {
                            val firstSegment = tag.subjectName.orEmpty().split(".")[0]
                            if (firstSegment.isNotEmpty()) {
                                val _ = namedReferencesInKDoc.add(firstSegment)
                            }
                        }
                        extractKDocBracketRefs(tag.content)
                    }
                }
            }
        }

        private fun extractKDocBracketRefs(content: String) {
            for (match in kotlinDocReferencesRegExp.findAll(content)) {
                val referenceNames = match.groupValues[1].split(".")
                val _ = namedReferencesInKDoc.add(referenceNames.first())
                val _ = namedReferencesInKDoc.add(referenceNames.last())
            }
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitImport(import: FirImport) {
            // do not collect references inside import directives
        }

        override fun visitResolvedImport(resolvedImport: FirResolvedImport) {
            // do not collect references inside import directives
        }

        override fun visitPackageDirective(packageDirective: FirPackageDirective) {
            // do not collect references inside package directives
        }

        override fun visitAnnotation(annotation: FirAnnotation) {
            handleAnnotation(annotation)
            annotation.acceptChildren(this)
        }

        override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
            handleAnnotation(annotationCall)
            annotationCall.acceptChildren(this)
        }

        override fun visitErrorAnnotationCall(errorAnnotationCall: FirErrorAnnotationCall) {
            handleAnnotation(errorAnnotationCall)
            errorAnnotationCall.acceptChildren(this)
        }

        private fun handleAnnotation(annotation: FirAnnotation) {
            val classId = annotation.toAnnotationClassIdSafe(session)
            if (classId != null) {
                val _ = usedFqNames.add(classId.asSingleFqName())
            }
            val typeRef = annotation.annotationTypeRef
            collectTypeRefNames(typeRef, isUnresolved = classId == null)
        }

        override fun visitResolvedTypeRef(resolvedTypeRef: FirResolvedTypeRef) {
            if (resolvedTypeRef.source?.kind == KtRealSourceElementKind) {
                val coneType = resolvedTypeRef.coneType
                registerConeType(coneType)
                collectTypeRefNames(resolvedTypeRef.delegatedTypeRef, isUnresolved = coneType is ConeErrorType)
            }
            resolvedTypeRef.acceptChildren(this)
        }

        override fun visitErrorTypeRef(errorTypeRef: FirErrorTypeRef) {
            if (errorTypeRef.source?.kind == KtRealSourceElementKind) {
                collectTypeRefNames(errorTypeRef.delegatedTypeRef, isUnresolved = true)
                val source = errorTypeRef.source
                if (errorTypeRef.delegatedTypeRef == null && lightTree != null && source != null) {
                    val text = lightTree.textOf(source.lighterASTNode).substringBefore('<').trim('`', '?')
                    if (text.isNotEmpty()) {
                        val firstSegment = text.substringBefore('.')
                        val _ = referencedNames.add(firstSegment)
                        val _ = unresolvedNames.add(firstSegment)
                    }
                }
            }
            errorTypeRef.acceptChildren(this)
        }

        override fun visitResolvedQualifier(resolvedQualifier: FirResolvedQualifier) {
            handleQualifier(resolvedQualifier)
            resolvedQualifier.acceptChildren(this)
        }

        override fun visitErrorResolvedQualifier(errorResolvedQualifier: FirErrorResolvedQualifier) {
            handleQualifier(errorResolvedQualifier)
            errorResolvedQualifier.acceptChildren(this)
        }

        private fun handleQualifier(resolvedQualifier: FirResolvedQualifier) {
            if (resolvedQualifier.source?.kind != KtRealSourceElementKind) return
            val qualifierSymbol = resolvedQualifier.qualifierSymbol
            if (qualifierSymbol != null) {
                val _ = usedFqNames.addAll(qualifierSymbol.fqNamesForImport())
                recordOuterClassFqNames(qualifierSymbol.classId)
            }
            val accessedObject = resolvedQualifier.accessedObjectSymbol
            if (accessedObject != null) {
                val _ = usedFqNames.addAll(accessedObject.fqNamesForImport())
                recordOuterClassFqNames(accessedObject.classId)
            }
            if (qualifierSymbol == null && accessedObject == null) {
                val unresolvedText = resolvedQualifier.relativeClassFqName?.pathSegments()?.firstOrNull()?.asString()
                    ?: lightTree?.let { tree ->
                        resolvedQualifier.source?.lighterASTNode?.let { tree.textOf(it).substringBefore('.').trim('`') }
                    }
                if (!unresolvedText.isNullOrEmpty()) {
                    val _ = unresolvedNames.add(unresolvedText)
                }
            }
            recordSourceIdentifier(resolvedQualifier)
        }

        override fun visitResolvedNamedReference(resolvedNamedReference: FirResolvedNamedReference) {
            handleResolvedReference(resolvedNamedReference)
            resolvedNamedReference.acceptChildren(this)
        }

        override fun visitResolvedCallableReference(resolvedCallableReference: FirResolvedCallableReference) {
            handleResolvedReference(resolvedCallableReference)
            resolvedCallableReference.acceptChildren(this)
        }

        override fun visitResolvedErrorReference(resolvedErrorReference: FirResolvedErrorReference) {
            handleResolvedReference(resolvedErrorReference)
            recordUnresolvedReference(resolvedErrorReference)
            resolvedErrorReference.acceptChildren(this)
        }

        private fun handleResolvedReference(resolvedNamedReference: FirResolvedNamedReference) {
            val _ = usedFqNames.addAll(resolvedNamedReference.resolvedSymbol.fqNamesForImport())
            if (resolvedNamedReference.source?.kind == KtRealSourceElementKind) {
                recordSourceIdentifier(resolvedNamedReference)
            }
        }

        override fun visitNamedReference(namedReference: FirNamedReference) {
            recordUnresolvedReference(namedReference)
            namedReference.acceptChildren(this)
        }

        override fun visitErrorNamedReference(errorNamedReference: FirErrorNamedReference) {
            recordUnresolvedReference(errorNamedReference)
            errorNamedReference.acceptChildren(this)
        }

        private fun recordUnresolvedReference(reference: FirNamedReference) {
            val nameStr = reference.name.asString().trim('`')
            if (nameStr.isNotEmpty() && !nameStr.startsWith('<')) {
                val _ = referencedNames.add(nameStr)
                val _ = unresolvedNames.add(nameStr)
            }
            if (reference.source?.kind == KtRealSourceElementKind) {
                val rawText = lightTree?.let { tree ->
                    reference.source?.lighterASTNode?.let { tree.textOf(it) }
                }
                if (rawText != null) {
                    for (segment in rawText.split('.')) {
                        val clean = segment.trim('`')
                        if (clean.isNotEmpty()) {
                            val _ = referencedNames.add(clean)
                            val _ = unresolvedNames.add(clean)
                        }
                    }
                }
            }
        }

        private fun recordSourceIdentifier(element: FirElement) {
            val source = element.source ?: return
            val text = lightTree?.textOf(source.lighterASTNode) ?: return
            for (segment in text.split('.')) {
                val clean = segment.trim('`')
                if (clean.isNotEmpty()) {
                    val _ = referencedNames.add(clean)
                }
            }
        }

        private fun registerConeType(type: ConeKotlinType) {
            for (annotation in type.customAnnotations) {
                annotation.accept(this)
            }
            val abbreviated = type.abbreviatedTypeOrSelf
            if (abbreviated !== type) {
                for (annotation in abbreviated.customAnnotations) {
                    annotation.accept(this)
                }
            }
            abbreviated.classId?.let { classId ->
                val _ = usedFqNames.add(classId.asSingleFqName())
                recordOuterClassFqNames(classId)
            }
            type.classId?.let { classId ->
                val _ = usedFqNames.add(classId.asSingleFqName())
                recordOuterClassFqNames(classId)
            }
            for (projection in type.typeArguments) {
                projection.type?.let(::registerConeType)
            }
        }

        private fun recordOuterClassFqNames(classId: ClassId) {
            var outer = classId.outerClassId
            while (outer != null) {
                val _ = nestedOuterFqNames.add(outer.asSingleFqName())
                outer = outer.outerClassId
            }
        }

        private fun collectTypeRefNames(typeRef: FirTypeRef?, isUnresolved: Boolean) {
            when (typeRef) {
                is FirResolvedTypeRef -> {
                    val error = typeRef.coneType is ConeErrorType
                    if (!error) {
                        registerConeType(typeRef.coneType)
                    }
                    collectTypeRefNames(typeRef.delegatedTypeRef, isUnresolved = isUnresolved || error)
                }

                is FirErrorTypeRef -> {
                    collectTypeRefNames(typeRef.delegatedTypeRef, isUnresolved = true)
                }

                is FirUserTypeRef -> {
                    val first = typeRef.qualifier.firstOrNull()?.name?.asString()
                    if (first != null) {
                        val _ = referencedNames.add(first)
                        if (isUnresolved) {
                            val _ = unresolvedNames.add(first)
                        }
                    }
                    for (part in typeRef.qualifier) {
                        for (arg in part.typeArgumentList.typeArguments) {
                            if (arg is FirTypeProjectionWithVariance) {
                                collectTypeRefNames(arg.typeRef, isUnresolved = isUnresolved)
                            }
                        }
                    }
                }

                is FirFunctionTypeRef -> {
                    collectTypeRefNames(typeRef.receiverTypeRef, isUnresolved = isUnresolved)
                    collectTypeRefNames(typeRef.returnTypeRef, isUnresolved = isUnresolved)
                    for (param in typeRef.parameters) {
                        collectTypeRefNames(param.returnTypeRef, isUnresolved = isUnresolved)
                    }
                }

                else -> Unit
            }
        }
    }

    companion object {
        private val kdocBlockRefTags = setOf("see", "throws", "exception")

        // kotlin language default operators
        private val operatorSet = setOf(
            "unaryPlus",
            "unaryMinus",
            "not",
            "inc",
            "dec",
            "plus",
            "minus",
            "times",
            "div",
            "mod",
            "rangeTo",
            "rangeUntil",
            "contains",
            "get",
            "set",
            "invoke",
            "plusAssign",
            "minusAssign",
            "timesAssign",
            "divAssign",
            "modAssign",
            "equals",
            "compareTo",
            "iterator",
            "getValue",
            "setValue",
            "provideDelegate",
        )

        private val kotlinDocReferencesRegExp = Regex("\\[([^]]+)](?!\\[)")
        private val componentNRegex = Regex("component\\d+")
    }
}

private fun FirBasedSymbol<*>.fqNamesForImport(): Set<FqName> =
    when (this) {
        is FirConstructorSymbol -> {
            setOfNotNull(callableId.classId?.asSingleFqName())
        }

        is FirClassLikeSymbol<*> -> {
            val fqName = if (this is FirRegularClassSymbol && resolvedStatus.isCompanion) {
                classId.outerClassId?.asSingleFqName()
            } else {
                classId.asSingleFqName()
            }
            setOfNotNull(fqName)
        }

        is FirCallableSymbol<*> -> callableFqNamesForImport()

        else -> emptySet()
    }

private fun FirCallableSymbol<*>.callableFqNamesForImport(): Set<FqName> {
    val id = callableId ?: return emptySet()
    val callableFqName = id.asSingleFqName()
    val callableName = id.callableName.asString()
    val classId = id.classId
    if (classId == null || callableName.isEmpty()) {
        return setOf(callableFqName)
    }
    val result = mutableSetOf(callableFqName)
    val classFqName = classId.asSingleFqName().asString()
    val _ = result.add(FqName("$classFqName.Companion.$callableName"))
    val outerClassId = classId.outerClassId
    if (outerClassId != null && classId.shortClassName == Name.identifier("Companion")) {
        val _ = result.add(FqName("${outerClassId.asSingleFqName().asString()}.$callableName"))
    }
    return result
}
