package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isProtected
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.kdocFor
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule will report any KDoc comments that refer to non-public properties of a class.
 * Clients do not need to know the implementation details.
 *
 * <noncompliant>
 * /**
 *  * Comment
 *  * [prop1] - non-public property
 *  * [prop2] - public property
 *  */
 * class Test {
 *     private val prop1 = 0
 *     val prop2 = 0
 * }
 * </noncompliant>
 *
 * <compliant>
 * /**
 *  * Comment
 *  * [prop2] - public property
 *  */
 * class Test {
 *     private val prop1 = 0
 *     val prop2 = 0
 * }
 * </compliant>
 *
 */
class KDocReferencesNonPublicProperty(config: Config) :
    Rule(config, "KDoc comments should not refer to non-public properties.") {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        if (regularClass.isObject || regularClass.source?.kind != KtRealSourceElementKind) return

        val comment = lightTree?.kdocFor(regularClass)?.rawText ?: return
        val privateProperties = mutableListOf<Pair<FirProperty, String>>()
        val publicNames = mutableSetOf<String>()

        collectMembers(
            container = regularClass,
            enclosingObjects = emptyList(),
            privateProperties = privateProperties,
            publicNames = publicNames,
        )

        for ((privateProperty, qualifiedName) in privateProperties) {
            if (
                qualifiedName !in publicNames &&
                comment.contains("[$qualifiedName]") &&
                !comment.contains("[$qualifiedName][")
            ) {
                report(
                    Finding(
                        Entity.atName(privateProperty, fileContext),
                        "The property ${privateProperty.name.asString()} " +
                            "is non-public and should not be referenced from KDoc comments.",
                    )
                )
            }
        }
    }

    // inspecting source-declared class members directly within the current file's FIR tree
    @OptIn(DirectDeclarationsAccess::class)
    private fun collectMembers(
        container: FirRegularClass,
        enclosingObjects: List<FirRegularClass>,
        privateProperties: MutableList<Pair<FirProperty, String>>,
        publicNames: MutableSet<String>,
    ) {
        val primaryCtorPropertiesByName = container.declarations
            .filterIsInstance<FirProperty>()
            .filter { it.source?.elementType == KtNodeTypes.VALUE_PARAMETER }
            .associateBy { it.name.asString() }

        val primaryCtor = container.declarations
            .filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary && it.source?.kind == KtRealSourceElementKind }
        if (primaryCtor != null) {
            for (param in primaryCtor.valueParameters) {
                val paramName = param.name.asString()
                val correspondingProperty = primaryCtorPropertiesByName[paramName]
                val isPublicOrProtected = correspondingProperty == null || !correspondingProperty.isNonPublicInherited(enclosingObjects)
                if (isPublicOrProtected) {
                    val _ = publicNames.add(qualifiedName(paramName, enclosingObjects))
                }
            }
        }

        for (declaration in container.declarations) {
            when (declaration) {
                is FirProperty -> {
                    if (declaration.isLocal || declaration.source?.kind != KtRealSourceElementKind) continue
                    val qName = qualifiedName(declaration.name.asString(), enclosingObjects)
                    if (declaration.isNonPublicInherited(enclosingObjects)) {
                        // only consider class body properties, not constructor parameters
                        if (declaration.source?.elementType == KtNodeTypes.PROPERTY) {
                            val _ = privateProperties.add(declaration to qName)
                        }
                    } else {
                        val _ = publicNames.add(qName)
                    }
                }
                is FirNamedFunction -> {
                    if (declaration.isLocal || declaration.source?.kind != KtRealSourceElementKind) continue
                    if (!declaration.isNonPublicInherited(enclosingObjects)) {
                        val _ = publicNames.add(qualifiedName(declaration.name.asString(), enclosingObjects))
                    }
                }
                is FirRegularClass -> {
                    if (declaration.source?.kind != KtRealSourceElementKind) continue
                    val nextObjects = if (declaration.isObject) {
                        enclosingObjects + declaration
                    } else {
                        emptyList()
                    }
                    collectMembers(declaration, nextObjects, privateProperties, publicNames)
                }
                else -> Unit
            }
        }
    }

    private fun FirMemberDeclaration.isNonPublicInherited(enclosingObjects: List<FirRegularClass>): Boolean {
        if (!isPublic && !isProtected) {
            return true
        }
        return enclosingObjects.any { !it.isPublic }
    }

    private fun qualifiedName(name: String, enclosingObjects: List<FirRegularClass>): String =
        if (enclosingObjects.isEmpty()) {
            name
        } else {
            enclosingObjects.joinToString(".") { it.name.asString() } + ".$name"
        }
}
