package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.isTopLevel
import dev.defekt.fir.utils.kdocFor
import dev.defekt.rules.comments.internal.isPublicInherited
import dev.defekt.rules.comments.internal.isPublicNotOverridden
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule will report any public property which does not have the required documentation.
 * This also includes public properties defined in a primary constructor.
 * If the codebase should have documentation on all public properties enable this rule to enforce this.
 * Overridden properties are excluded by this rule.
 */
class UndocumentedPublicProperty(config: Config) : Rule(config, "Public properties require documentation.") {

    @Configuration("if protected functions should be searched")
    private val searchProtectedProperty: Boolean by config(false)

    @Configuration("ignores a enum entries when set to true")
    private val ignoreEnumEntries: Boolean by config(false)

    private val enclosingClasses = ArrayDeque<FirClass>()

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

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        enclosingClasses.addLast(anonymousObject)
        try {
            super.visitAnonymousObject(anonymousObject)
        } finally {
            val _ = enclosingClasses.removeLast()
        }
    }

    override fun visitProperty(property: FirProperty) {
        val source = property.source
        if (!property.isLocal && source != null) {
            if (source.kind == KtFakeSourceElementKind.PropertyFromParameter &&
                source.elementType == KtNodeTypes.VALUE_PARAMETER
            ) {
                checkPrimaryConstructorProperty(property)
            } else if (source.kind == KtRealSourceElementKind && source.elementType == KtNodeTypes.PROPERTY) {
                if (enclosingClasses.isPublicInherited(searchProtectedProperty) && property.shouldBeDocumented()) {
                    reportProperty(property, property.name.asString())
                }
            }
        }
        super.visitProperty(property)
    }

    override fun visitEnumEntry(enumEntry: FirEnumEntry) {
        super.visitEnumEntry(enumEntry)
        if (
            !ignoreEnumEntries &&
            enclosingClasses.isPublicInherited(searchProtectedProperty) &&
            lightTree?.kdocFor(enumEntry) == null
        ) {
            reportProperty(enumEntry, enumEntry.name.asString())
        }
    }

    private fun checkPrimaryConstructorProperty(property: FirProperty) {
        if (!enclosingClasses.isPublicInherited(considerProtectedAsPublic = false)) return
        if (!property.isPublicNotOverridden(considerProtectedAsPublic = false)) return
        val enclosingComment = enclosingClasses.lastOrNull()?.let { lightTree?.kdocFor(it)?.rawText }
        val paramNode = property.source?.lighterASTNode
        val hasOwnKDoc = paramNode != null && lightTree?.kdocNodeForNode(paramNode) != null
        if (isUndocumented(property.name.asString(), enclosingComment) && !hasOwnKDoc) {
            reportProperty(property, property.name.asString())
        }
    }

    private fun FirProperty.shouldBeDocumented(): Boolean {
        val enclosingClass = enclosingClasses.lastOrNull()
        val enclosingComment = enclosingClass?.let { lightTree?.kdocFor(it)?.rawText }
        return lightTree?.kdocFor(this) == null &&
            (isTopLevel || enclosingClass?.isPublic == true) &&
            isPublicNotOverridden(searchProtectedProperty) &&
            isUndocumented(name.asString(), enclosingComment)
    }

    private fun isUndocumented(name: String, comment: String?): Boolean =
        comment == null || isNotReferenced(name, comment)

    private fun isNotReferenced(name: String, comment: String): Boolean =
        !comment.contains("[$name]") && !comment.contains("@property $name") && !comment.contains("@param $name")

    private fun reportProperty(declaration: FirDeclaration, name: String) {
        report(
            Finding(
                Entity.atName(declaration, fileContext),
                "The property $name is missing documentation.",
            )
        )
    }
}
