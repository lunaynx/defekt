package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isConst
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPrivate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Classes which implement the `Serializable` interface should also correctly declare a `serialVersionUID`.
 * This rule verifies that a `serialVersionUID` was correctly defined and declared as `private`.
 *
 * [More about `SerialVersionUID`](https://docs.oracle.com/javase/7/docs/api/java/io/Serializable.html)
 *
 * <noncompliant>
 * class IncorrectSerializable : Serializable {
 *
 *     companion object {
 *         val serialVersionUID = 1 // wrong declaration for UID
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class CorrectSerializable : Serializable {
 *
 *     companion object {
 *         private const val serialVersionUID = 1L
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class SerialVersionUIDInSerializableClass(config: Config) :
    Rule(
        config,
        "A class which implements the Serializable interface does not define a correct serialVersionUID field. " +
            "The serialVersionUID field should be a private constant long value inside a companion object."
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        if (regularClass.isInterface || regularClass.isCompanion) return
        if (!isImplementingSerializable(regularClass)) return

        if (regularClass.isObject) {
            val finding = searchSerialVersionUIDFinding(regularClass) ?: return
            reportFinding(finding)
        } else {
            val companionObject = regularClass.sourceDeclarations()
                .filterIsInstance<FirRegularClass>()
                .firstOrNull { it.isCompanion }
            if (companionObject == null) {
                report(
                    Finding(
                        Entity.atName(regularClass, fileContext),
                        regularClass.getIssueMessage("class"),
                    )
                )
            } else {
                val finding = searchSerialVersionUIDFinding(companionObject, regularClass) ?: return
                reportFinding(finding)
            }
        }
    }

    private fun reportFinding(finding: SerialVersionUIDFindings) {
        report(
            Finding(
                Entity.atName(finding.violatingElement, fileContext),
                finding.issueMsg,
            )
        )
    }

    private fun isImplementingSerializable(regularClass: FirRegularClass): Boolean =
        regularClass.superTypeRefs.any { superTypeRef ->
            if (superTypeRef.source?.kind != KtRealSourceElementKind) return@any false
            superTypeRef.coneTypeOrNull?.classId == SERIALIZABLE_CLASS_ID
        }

    private fun searchSerialVersionUIDFinding(
        declaration: FirRegularClass,
        parentDeclaration: FirRegularClass = declaration,
    ): SerialVersionUIDFindings? {
        val property = declaration.sourceDeclarations()
            .filterIsInstance<FirProperty>()
            .firstOrNull { it.name.asString() == "serialVersionUID" }
            ?: return SerialVersionUIDFindings(
                parentDeclaration,
                parentDeclaration.getIssueMessage(
                    if (parentDeclaration.isObject) "object" else "class"
                ),
            )
        val isPropertyPrivate = declaration.isPrivate || property.isPrivate
        return if (property.isConst && isLongProperty(property) && isPropertyPrivate) {
            null
        } else {
            SerialVersionUIDFindings(
                property,
                "The property `serialVersionUID` signature is not correct. `serialVersionUID` should be " +
                    "`private` and `constant` and its type should be `Long`",
            )
        }
    }

    private fun FirRegularClass.getIssueMessage(typeOfDeclaration: String): String =
        "The $typeOfDeclaration ${name.asString()} " +
            "implements the `Serializable` interface and should thus define a `serialVersionUID`."

    private fun isLongProperty(property: FirProperty): Boolean =
        property.returnTypeRef.coneTypeOrNull?.classId == StandardClassIds.Long

    // direct source declarations are sufficient because serialVersionUID must be declared directly on the class/companion
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.sourceDeclarations(): List<FirDeclaration> = declarations

    private data class SerialVersionUIDFindings(val violatingElement: FirDeclaration, val issueMsg: String)

    companion object {
        private val SERIALIZABLE_CLASS_ID = ClassId(FqName("java.io"), Name.identifier("Serializable"))
    }
}
