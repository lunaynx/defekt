package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.fullyQualifiedNameGlobToRegex
import dev.defekt.fir.utils.isFunctionType
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.builtins.jvm.JavaToKotlinClassMap
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirPackageDirective
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirImport
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.declarations.FirResolvedImport
import org.jetbrains.kotlin.fir.declarations.FirTypeParameterRefsOwner
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.scopes.impl.declaredMemberScope
import org.jetbrains.kotlin.fir.scopes.processClassifiersByName
import org.jetbrains.kotlin.fir.symbols.FirBasedSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirFunctionTypeRef
import org.jetbrains.kotlin.fir.types.FirResolvedTypeRef
import org.jetbrains.kotlin.fir.types.FirTypeProjectionWithVariance
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.FirUserTypeRef
import org.jetbrains.kotlin.fir.types.abbreviatedTypeOrSelf
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * This rule reports unnecessary fully qualified class names and function calls.
 * The fully qualified names can be replaced with imports to make the code more readable.
 *
 * The rule does not report:
 * - Import statements
 * - Package declarations
 * - String literals
 * - Nested class references without packages (e.g., Outer.Inner)
 * - Fully qualified names that were ignored by configuration
 *
 * See [PMD UnnecessaryFullyQualifiedName](https://pmd.github.io/latest/pmd_rules_java_codestyle.html#unnecessaryfullyqualifiedname)
 * for a similar rule in the Java ecosystem.
 *
 * <noncompliant>
 * class Foo {
 *     fun bar(): java.util.List<String> {
 *         val date = java.time.LocalDate.now()
 *         return java.util.ArrayList()
 *     }
 *     fun baz() {
 *         kotlin.io.println("Hello")
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * import java.time.LocalDate
 * import java.util.ArrayList
 * import java.util.List
 *
 * class Foo {
 *     fun bar(): List<String> {
 *         val date = LocalDate.now()
 *         return ArrayList()
 *     }
 *     fun baz() {
 *         println("Hello")
 *     }
 * }
 * </compliant>
 */
class UnnecessaryFullyQualifiedName(config: Config) :
    Rule(config, "Unnecessary fully qualified names make code harder to read. Use imports instead.") {

    @Configuration(
        "fully qualified names that are ignored, for example `['java.lang.String', 'kotlin.**.*', " +
            "'java.util.*List', 'java.net.UR?']`",
    )
    private val ignoredFullyQualifiedNames: List<Regex> by config(emptyList<String>()) {
        it.distinct().map { fqn ->
            fqn.fullyQualifiedNameGlobToRegex()
        }
    }

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        val unqualifiedUsedNames = collectUnqualifiedUsedNames(tree)
        val visitor = FqnVisitor(
            file = root,
            session = session,
            tree = tree,
            ignoredPatterns = ignoredFullyQualifiedNames,
            unqualifiedUsedNames = unqualifiedUsedNames,
            onFinding = ::report,
        )
        root.accept(visitor)
    }

    private fun report(entity: Entity, message: String) {
        report(Finding(entity, message))
    }

    private inner class FqnVisitor(
        private val file: FirFile,
        private val session: FirSession,
        private val tree: LightTreeContext,
        private val ignoredPatterns: List<Regex>,
        private val unqualifiedUsedNames: Set<Name>,
        private val onFinding: (Entity, String) -> Unit,
    ) : FirVisitorVoid() {

        private val enclosingStack = ArrayDeque<FirElement>()
        private val reportedRanges = mutableSetOf<Pair<Int, Int>>()

        override fun visitElement(element: FirElement) {
            enclosingStack.addLast(element)
            try {
                element.acceptChildren(this)
            } finally {
                val _ = enclosingStack.removeLast()
            }
        }

        override fun visitImport(import: FirImport) {
            // ignore import directives
        }

        override fun visitResolvedImport(resolvedImport: FirResolvedImport) {
            // ignore import directives
        }

        override fun visitPackageDirective(packageDirective: FirPackageDirective) {
            // ignore package directives
        }

        override fun visitStringConcatenationCall(stringConcatenationCall: FirStringConcatenationCall) {
            // ignore expressions inside string interpolation
        }

        override fun visitPropertyAccessor(propertyAccessor: FirPropertyAccessor) {
            if (propertyAccessor.source?.kind != KtRealSourceElementKind) return
            visitElement(propertyAccessor)
        }

        override fun visitResolvedTypeRef(resolvedTypeRef: FirResolvedTypeRef) {
            if (resolvedTypeRef.source?.kind == KtRealSourceElementKind) {
                checkTypeRef(resolvedTypeRef.delegatedTypeRef, resolvedTypeRef.coneType)
            }
            visitElement(resolvedTypeRef)
        }

        override fun visitGetClassCall(getClassCall: FirGetClassCall) {
            checkClassLiteral(getClassCall)
            visitElement(getClassCall)
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            checkQualifiedAccess(functionCall)
            visitElement(functionCall)
        }

        override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
            checkQualifiedAccess(propertyAccessExpression)
            visitElement(propertyAccessExpression)
        }

        private fun checkTypeRef(
            typeRef: FirTypeRef?,
            coneType: ConeKotlinType?,
        ) {
            when (typeRef) {
                is FirResolvedTypeRef -> {
                    checkTypeRef(typeRef.delegatedTypeRef, typeRef.coneType)
                }

                is FirFunctionTypeRef -> {
                    val typeArgs = coneType?.takeIf { it.isFunctionType(session) }?.typeArguments.orEmpty()
                    val contextCount = typeRef.contextParameterTypeRefs.size
                    val hasReceiver = typeRef.receiverTypeRef != null
                    typeRef.contextParameterTypeRefs.forEachIndexed { idx, ctxRef ->
                        checkTypeRef(ctxRef, typeArgs.getOrNull(idx)?.type)
                    }
                    val receiverOffset = contextCount
                    if (hasReceiver) {
                        val recvRef = typeRef.receiverTypeRef
                        checkTypeRef(recvRef, typeArgs.getOrNull(receiverOffset)?.type)
                    }
                    val paramOffset = receiverOffset + if (hasReceiver) 1 else 0
                    typeRef.parameters.forEachIndexed { idx, param ->
                        checkTypeRef(param.returnTypeRef, typeArgs.getOrNull(paramOffset + idx)?.type)
                    }
                    val returnConeType = typeArgs.lastOrNull()?.type
                    checkTypeRef(typeRef.returnTypeRef, returnConeType)
                }

                is FirUserTypeRef -> {
                    checkUserTypeRef(typeRef, coneType)
                    // recurse into nested type arguments, matching FIR's inner-to-outer argument ordering
                    val coneArgs = coneType?.typeArguments.orEmpty()
                    var argIndex = 0
                    for (part in typeRef.qualifier.asReversed()) {
                        for (arg in part.typeArgumentList.typeArguments) {
                            val coneArgType = coneArgs.getOrNull(argIndex)?.type
                            argIndex++
                            if (arg is FirTypeProjectionWithVariance) {
                                checkTypeRef(arg.typeRef, coneArgType)
                            }
                        }
                    }
                }

                else -> Unit
            }
        }

        private fun checkUserTypeRef(
            userTypeRef: FirUserTypeRef,
            coneType: ConeKotlinType?,
        ) {
            val source = userTypeRef.source
            if (source.kind != KtRealSourceElementKind) return
            val node = unwrapNullableNode(source.lighterASTNode)
            val rawText = tree.textOf(node)
            val qualifiedName = rawText.substringBefore('<').trim()
            if (!qualifiedName.contains('.')) return

            val resolvedClassId = resolveWrittenTypeClassId(qualifiedName, coneType) ?: return
            val candidate = resolvedClassId.asFqNameString()
            if (ignoredPatterns.any { it.matches(candidate) }) return

            val packageFqName = resolvedClassId.packageFqName.asString()
            if (packageFqName.isBlank()) return
            if (!qualifiedName.startsWith("$packageFqName.")) return

            val symbol = lookupClassSymbol(resolvedClassId)
            if (hasNameCollision(resolvedClassId, symbol)) return

            reportOnce(
                node = node,
                message = "Fully qualified class name '$qualifiedName' can be replaced with an import.",
            )
        }

        private fun checkClassLiteral(getClassCall: FirGetClassCall) {
            val argument = getClassCall.argument
            val receiverSource = argument.source ?: return
            if (receiverSource.kind != KtRealSourceElementKind) return
            val receiverNode = receiverSource.lighterASTNode
            val receiverText = tree.textOf(receiverNode)
            if (!receiverText.contains('.')) return

            val resolvedClassId = when (argument) {
                is FirResolvedQualifier -> resolveQualifierClassId(argument, receiverText)
                else -> resolveWrittenTypeClassId(receiverText, argument.resolvedType)
            } ?: return

            val candidate = resolvedClassId.asFqNameString()
            if (ignoredPatterns.any { it.matches(candidate) }) return

            val packageFqName = resolvedClassId.packageFqName.asString()
            if (packageFqName.isBlank()) return
            if (!receiverText.startsWith("$packageFqName.")) return

            val symbol = lookupClassSymbol(resolvedClassId)
            if (hasNameCollision(resolvedClassId, symbol)) return

            reportOnce(
                node = receiverNode,
                message = "Fully qualified class reference '$receiverText' can be replaced with an import.",
            )
        }

        private fun checkQualifiedAccess(expression: FirQualifiedAccessExpression) {
            val source = expression.source ?: return
            if (source.kind != KtRealSourceElementKind) return

            // skip instance-receiver calls (e.g. `val kotlin = Foo(); kotlin.run {}` or `test.A()`)
            val explicitReceiver = expression.explicitReceiver
            if (explicitReceiver != null && explicitReceiver !is FirResolvedQualifier) return

            val dotNode = findEnclosingDotQualifiedNode(source.lighterASTNode) ?: return
            val dotChildren = tree.children(dotNode).filterNot(tree::isWhitespaceOrComment)
            if (dotChildren.size < 3) return
            val receiverNode = dotChildren.first()
            val selectorNode = dotChildren.last()

            val receiverText = tree.textOf(receiverNode)
            val selectorText = extractSelectorCalleeText(selectorNode) ?: return

            val symbol = expression.resolvedCallableSymbol() ?: return
            val isSamConstructor = symbol.origin == FirDeclarationOrigin.SamConstructor
            val isConstructor = symbol is FirConstructorSymbol || isSamConstructor

            val targetClassId = resolveCallableClassId(symbol, isConstructor, receiverText, selectorText)
            val candidate = targetClassId?.asFqNameString()
                ?: symbol.callableId?.asSingleFqName()?.asString()
                ?: return
            if (ignoredPatterns.any { it.matches(candidate) }) return

            val packageFqName = targetClassId?.packageFqName?.asString()
                ?: symbol.callableId?.packageName?.asString()
                ?: return
            if (packageFqName.isBlank()) return
            if (receiverText != packageFqName && !receiverText.startsWith("$packageFqName.")) return

            if (targetClassId != null) {
                val classSymbol = lookupClassSymbol(targetClassId)
                if (hasNameCollision(targetClassId, classSymbol)) return
            } else {
                if (hasCallableNameCollision(symbol)) return
            }

            val isMemberAccessOnClass = targetClassId != null && !isConstructor
            if (isMemberAccessOnClass) {
                reportOnce(
                    node = receiverNode,
                    message = "Fully qualified class reference '$receiverText' can be replaced with an import.",
                )
            } else {
                val kind = if (isConstructor) "class reference" else "function call"
                reportOnce(
                    node = dotNode,
                    message = "Fully qualified $kind '$receiverText.$selectorText' can be replaced with an import.",
                )
            }
        }

        private fun findEnclosingDotQualifiedNode(node: LighterASTNode): LighterASTNode? {
            if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) return node
            val parent = tree.parent(node) ?: return null
            if (parent.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION) return null
            val meaningful = tree.children(parent).filterNot(tree::isWhitespaceOrComment)
            return if (meaningful.lastOrNull() === node) parent else null
        }

        private fun extractSelectorCalleeText(selectorNode: LighterASTNode): String? {
            if (selectorNode.tokenType == KtNodeTypes.CALL_EXPRESSION) {
                val callee = tree.children(selectorNode).firstOrNull { !tree.isWhitespaceOrComment(it) } ?: return null
                return tree.textOf(callee).substringBefore('<').trim().takeIf { it.isNotEmpty() }
            }
            return tree.textOf(selectorNode).trim().takeIf { it.isNotEmpty() }
        }

        private fun resolveCallableClassId(
            symbol: FirCallableSymbol<*>,
            isConstructor: Boolean,
            receiverText: String,
            selectorText: String,
        ): ClassId? {
            if (isConstructor) {
                val direct = (symbol as? FirConstructorSymbol)?.callableId?.classId
                    ?: symbol.resolvedReturnType.classId
                if (direct != null) {
                    val writtenFull = "$receiverText.$selectorText"
                    return matchWrittenOrMappedClassId(writtenFull, direct)
                }
                return null
            }
            val rawClassId = symbol.callableId?.classId ?: return null
            val unwrapped = unwrapCompanionClassId(rawClassId, receiverText)
            return matchWrittenOrMappedClassId(receiverText, unwrapped)
        }

        private fun unwrapCompanionClassId(classId: ClassId, writtenText: String): ClassId {
            val outer = classId.outerClassId ?: return classId
            val outerFq = outer.asFqNameString()
            return if (writtenText == outerFq) outer else classId
        }

        private fun resolveQualifierClassId(qualifier: FirResolvedQualifier, writtenText: String): ClassId? {
            val pkg = qualifier.packageFqName
            val rel = qualifier.relativeClassFqName
            if (!pkg.isRoot && rel != null && !rel.isRoot) {
                val writtenClassId = ClassId(pkg, rel, isLocal = false)
                if (writtenText.startsWith("${pkg.asString()}.")) {
                    return writtenClassId
                }
            }
            val symClassId = qualifier.qualifierSymbol?.classId ?: qualifier.accessedObjectSymbol?.classId
            return symClassId?.let { matchWrittenOrMappedClassId(writtenText, it) }
        }

        private fun resolveWrittenTypeClassId(writtenName: String, coneType: ConeKotlinType?): ClassId? {
            val fromAbbreviated = coneType?.abbreviatedTypeOrSelf?.classId
            if (fromAbbreviated != null) {
                val matched = matchWrittenOrMappedClassId(writtenName, fromAbbreviated)
                if (matched != null) return matched
            }
            val fromExpanded = coneType?.classId
            if (fromExpanded != null) {
                val matched = matchWrittenOrMappedClassId(writtenName, fromExpanded)
                if (matched != null) return matched
            }
            return lookupClassIdByWrittenSegments(writtenName)
        }

        private fun matchWrittenOrMappedClassId(writtenName: String, resolved: ClassId): ClassId? {
            val pkg = resolved.packageFqName.asString()
            if (pkg.isNotBlank() && writtenName.startsWith("$pkg.")) {
                return resolved
            }
            val mappedJava = JavaToKotlinClassMap.mapKotlinToJava(resolved.asSingleFqName().toUnsafe())
            if (mappedJava != null) {
                val javaPkg = mappedJava.packageFqName.asString()
                if (javaPkg.isNotBlank() && writtenName.startsWith("$javaPkg.")) {
                    return mappedJava
                }
            }
            return lookupClassIdByWrittenSegments(writtenName)
        }

        private fun lookupClassIdByWrittenSegments(writtenName: String): ClassId? {
            val segments = writtenName.split('.')
            if (segments.size < 2) return null
            for (splitIndex in segments.size - 1 downTo 1) {
                val pkg = FqName(segments.subList(0, splitIndex).joinToString("."))
                val rel = FqName(segments.subList(splitIndex, segments.size).joinToString("."))
                val candidate = ClassId(pkg, rel, isLocal = false)
                if (lookupClassSymbol(candidate) != null) {
                    return candidate
                }
            }
            return null
        }

        private fun lookupClassSymbol(classId: ClassId): FirClassLikeSymbol<*>? =
            session.symbolProvider.getClassLikeSymbolByClassId(classId)
                ?: JavaToKotlinClassMap.mapJavaToKotlin(classId.asSingleFqName())
                    ?.let { session.symbolProvider.getClassLikeSymbolByClassId(it) }

        private fun hasNameCollision(classId: ClassId, symbol: FirClassLikeSymbol<*>?): Boolean {
            val simpleName = classId.shortClassName
            if (isShadowedByTypeParameter(simpleName)) return true
            if (hasLocalOrImportOrPackageCollision(simpleName, targetFqName = classId.asSingleFqName(), targetSymbol = symbol)) {
                return true
            }
            // check outer class chain so nested types cannot simplify through a colliding outer class
            var outerId = classId.outerClassId
            while (outerId != null) {
                if (hasNameCollision(outerId, lookupClassSymbol(outerId))) return true
                outerId = outerId.outerClassId
            }
            return false
        }

        private fun hasCallableNameCollision(symbol: FirCallableSymbol<*>): Boolean {
            val callableId = symbol.callableId ?: return false
            return hasLocalOrImportOrPackageCollision(
                name = callableId.callableName,
                targetFqName = callableId.asSingleFqName(),
                targetSymbol = symbol,
            )
        }

        private fun isShadowedByTypeParameter(name: Name): Boolean =
            enclosingStack.any { element ->
                element is FirTypeParameterRefsOwner &&
                    element.typeParameters.any { it.symbol.name == name }
            }

        private fun hasLocalOrImportOrPackageCollision(
            name: Name,
            targetFqName: FqName,
            targetSymbol: FirBasedSymbol<*>?,
        ): Boolean {
            if (hasEnclosingScopeCollision(name, targetSymbol)) return true
            if (hasExplicitImportCollision(name, targetFqName, targetSymbol)) return true
            if (hasSamePackageCollision(name, targetFqName, targetSymbol)) return true
            return false
        }

        private fun hasEnclosingScopeCollision(name: Name, targetSymbol: FirBasedSymbol<*>?): Boolean {
            for (index in enclosingStack.indices) {
                when (val element = enclosingStack[index]) {
                    is FirClass -> {
                        val classSymbol = element.symbol
                        if (classSymbol.classId.shortClassName == name && !isSameSymbol(classSymbol, targetSymbol)) {
                            return true
                        }
                        if (classHasMemberNamed(classSymbol, name, targetSymbol)) return true
                    }

                    is FirFunction -> {
                        if (element.valueParameters.any { it.name == name && !isSameSymbol(it.symbol, targetSymbol) }) {
                            return true
                        }
                    }

                    is FirBlock -> {
                        val currentStmt = enclosingStack.getOrNull(index + 1)
                        for (stmt in element.statements) {
                            if (stmt === currentStmt) break
                            when (stmt) {
                                is FirProperty -> if (stmt.name == name && !isSameSymbol(stmt.symbol, targetSymbol)) return true
                                is FirClass -> if (stmt.symbol.classId.shortClassName == name && !isSameSymbol(stmt.symbol, targetSymbol)) return true
                                else -> Unit
                            }
                        }
                    }

                    else -> Unit
                }
            }
            return false
        }

        private fun classHasMemberNamed(
            classSymbol: FirClassSymbol<*>,
            name: Name,
            targetSymbol: FirBasedSymbol<*>?,
        ): Boolean {
            val scope = session.declaredMemberScope(classSymbol, memberRequiredPhase = null)
            var collided = false
            scope.processClassifiersByName(name) { sym ->
                if (!isSameSymbol(sym, targetSymbol)) collided = true
            }
            if (collided) return true
            scope.processFunctionsByName(name) { sym ->
                if (!isSameSymbol(sym, targetSymbol)) collided = true
            }
            if (collided) return true
            scope.processPropertiesByName(name) { sym ->
                if (!isSameSymbol(sym, targetSymbol)) collided = true
            }
            return collided
        }

        private fun hasExplicitImportCollision(
            name: Name,
            targetFqName: FqName,
            targetSymbol: FirBasedSymbol<*>?,
        ): Boolean {
            for (import in file.imports) {
                if (import.isAllUnder) continue
                val importedName = import.aliasName ?: import.importedFqName?.shortName() ?: continue
                if (importedName != name) continue
                if (import.aliasName != null) return true
                val importedFqName = import.importedFqName ?: continue
                if (importedFqName != targetFqName && !matchesMappedFqName(importedFqName, targetSymbol)) {
                    return true
                }
            }
            return false
        }

        private fun hasSamePackageCollision(
            name: Name,
            targetFqName: FqName,
            targetSymbol: FirBasedSymbol<*>?,
        ): Boolean {
            val hasExplicitImport = file.imports.any { import ->
                !import.isAllUnder && (import.aliasName ?: import.importedFqName?.shortName()) == name
            }
            if (hasExplicitImport) return false
            if (name !in unqualifiedUsedNames) return false

            val currentPkg = file.packageDirective.packageFqName
            val pkgClassId = ClassId(currentPkg, name)
            val pkgClass = session.symbolProvider.getClassLikeSymbolByClassId(pkgClassId)
            if (pkgClass != null && pkgClassId.asSingleFqName() != targetFqName && !isSameSymbol(pkgClass, targetSymbol)) {
                return true
            }
            val pkgCallables = session.symbolProvider.getTopLevelCallableSymbols(currentPkg, name)
            return pkgCallables.any { callable ->
                callable.callableId?.asSingleFqName() != targetFqName && !isSameSymbol(callable, targetSymbol)
            }
        }

        private fun isSameSymbol(candidate: FirBasedSymbol<*>, target: FirBasedSymbol<*>?): Boolean {
            if (target == null) return false
            return candidate == target
        }

        private fun matchesMappedFqName(importedFqName: FqName, targetSymbol: FirBasedSymbol<*>?): Boolean {
            val targetClassId = (targetSymbol as? FirClassLikeSymbol<*>)?.classId ?: return false
            if (targetClassId.asSingleFqName() == importedFqName) return true
            val mappedKotlin = JavaToKotlinClassMap.mapJavaToKotlin(importedFqName)
            return mappedKotlin != null && mappedKotlin == targetClassId
        }

        private fun unwrapNullableNode(node: LighterASTNode): LighterASTNode {
            if (node.tokenType == KtNodeTypes.NULLABLE_TYPE) {
                return tree.firstChildOfType(node, KtNodeTypes.USER_TYPE) ?: node
            }
            if (node.tokenType == KtNodeTypes.TYPE_REFERENCE) {
                val nullable = tree.firstChildOfType(node, KtNodeTypes.NULLABLE_TYPE)
                if (nullable != null) {
                    return tree.firstChildOfType(nullable, KtNodeTypes.USER_TYPE) ?: nullable
                }
                return tree.firstChildOfType(node, KtNodeTypes.USER_TYPE) ?: node
            }
            return node
        }

        private fun reportOnce(node: LighterASTNode, message: String) {
            val range = tree.startOffset(node) to tree.endOffset(node)
            if (reportedRanges.add(range)) {
                onFinding(Entity.from(node, fileContext), message)
            }
        }
    }
}

private fun collectUnqualifiedUsedNames(tree: LightTreeContext): Set<Name> {
    val result = mutableSetOf<Name>()
    val stack = ArrayDeque<LighterASTNode>()
    stack.addLast(tree.root)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val type = current.tokenType
        if (type == KtNodeTypes.IMPORT_LIST || type == KtNodeTypes.PACKAGE_DIRECTIVE) continue

        if (type == KtNodeTypes.REFERENCE_EXPRESSION) {
            if (!isQualifiedSelectorReference(tree, current)) {
                val name = tree.textOf(current).trim('`')
                if (name.isNotEmpty() && Name.isValidIdentifier(name)) {
                    val _ = result.add(Name.identifier(name))
                }
            }
        }

        val children = tree.children(current)
        for (idx in children.indices.reversed()) {
            stack.addLast(children[idx])
        }
    }
    return result
}

private fun isQualifiedSelectorReference(tree: LightTreeContext, refNode: LighterASTNode): Boolean {
    val parent = tree.parent(refNode) ?: return false
    return when (parent.tokenType) {
        KtNodeTypes.USER_TYPE -> tree.firstChildOfType(parent, KtNodeTypes.USER_TYPE) != null

        KtNodeTypes.DOT_QUALIFIED_EXPRESSION, KtNodeTypes.SAFE_ACCESS_EXPRESSION -> {
            val meaningful = tree.children(parent).filterNot(tree::isWhitespaceOrComment)
            meaningful.lastOrNull() === refNode
        }

        KtNodeTypes.CALL_EXPRESSION -> {
            val grandParent = tree.parent(parent) ?: return false
            if (grandParent.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                grandParent.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
            ) {
                val meaningful = tree.children(grandParent).filterNot(tree::isWhitespaceOrComment)
                meaningful.lastOrNull() === parent
            } else {
                false
            }
        }

        KtNodeTypes.CALLABLE_REFERENCE_EXPRESSION -> {
            val meaningful = tree.children(parent).filterNot(tree::isWhitespaceOrComment)
            meaningful.lastOrNull() === refNode && meaningful.size >= 3
        }

        else -> false
    }
}
