package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.KDocTagModel
import dev.defekt.fir.utils.ParsedKDoc
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.kdocFor
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirTypeParameter
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag
import java.util.Locale

/**
 * This rule will report any class, function or constructor with KDoc that does not match the declaration signature.
 * If KDoc is not present or does not contain any @param or @property tags, rule violation will not be reported.
 * By default, both type and value parameters need to be matched and declarations orders must be preserved. You can
 * turn off these features using configuration options.
 *
 * Every mismatch is reported separately, so that each finding points at a single problem of the documentation.
 *
 * Set `exhaustive` to `false` to only check that documented parameters are valid without requiring all
 * parameters to be documented. This is useful when documentation is used sparingly and only where it is really needed.
 *
 * <noncompliant>
 * /**
 *  * @param someParam
 *  * @property someProp
 *  */
 * class MyClass(otherParam: String, val otherProp: String)
 *
 * /**
 *  * @param T
 *  * @param someParam
 *  */
 * fun <T, S> myFun(someParam: String)
 *
 * </noncompliant>
 *
 * <compliant>
 * /**
 *  * @param someParam
 *  * @property someProp
 *  */
 * class MyClass(someParam: String, val someProp: String)
 *
 * /**
 *  * @param T
 *  * @param S
 *  * @param someParam
 *  */
 * fun <T, S> myFun(someParam: String)
 *
 * </compliant>
 */
// rule requires dedicated helpers for classes, constructors, functions, and KDoc tag matching
@Suppress("TooManyFunctions")
class OutdatedDocumentation(config: Config) :
    Rule(config, "KDoc comments should match the actual function or class signature") {

    @Configuration("if type parameters should be matched")
    private val matchTypeParameters: Boolean by config(true)

    @Configuration("if the order of declarations should be preserved")
    private val matchDeclarationsOrder: Boolean by config(true)

    @Configuration("if we allow constructor parameters to be marked as @param instead of @property")
    private val allowParamOnConstructorProperties: Boolean by config(false)

    @Configuration(
        "if true, all parameters must be documented; " +
            "if false, only documented parameters are validated against the declaration",
    )
    private val exhaustive: Boolean by config(true)

    private inline val DeclarationType.displayName: String
        get() = name.lowercase(Locale.ROOT)

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        if (regularClass.isObject || regularClass.source?.kind != KtRealSourceElementKind) return

        // inspecting source-declared constructor and primary constructor properties in the current file
        @OptIn(DirectDeclarationsAccess::class)
        val declarations = regularClass.declarations
        val primaryConstructor = declarations
            .filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary && it.source?.kind == KtRealSourceElementKind }
        val primaryCtorProperties = declarations
            .filterIsInstance<FirProperty>()
            .filter { it.source?.elementType == KtNodeTypes.VALUE_PARAMETER }
            .associateBy { it.name.asString() }

        val classDeclarations = getClassDeclarations(regularClass, primaryConstructor, primaryCtorProperties)
        val overridePropertyNames = primaryCtorProperties.values
            .filter { it.isOverride }
            .map { it.name.asString() }
            .toSet()

        val violations = getOutdatedDocumentationViolations(regularClass, overridePropertyNames) { classDeclarations }
        if (violations.isNotEmpty() && (
                !isInternalOrPrivate(primaryConstructor) ||
                    getOutdatedDocumentationViolations(regularClass, overridePropertyNames) {
                        classDeclarations.filterNot { it.type == DeclarationType.PARAM }
                    }.isNotEmpty()
                )
        ) {
            violations.forEach { message ->
                reportFinding(regularClass, message)
            }
        }
    }

    override fun visitConstructor(constructor: FirConstructor) {
        super.visitConstructor(constructor)
        if (constructor.isPrimary || constructor.source?.kind != KtRealSourceElementKind) return
        getOutdatedDocumentationViolations(constructor) {
            getDeclarationsForValueParameters(constructor.valueParameters, emptyMap())
        }.forEach { message ->
            reportFinding(constructor, message)
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        if (namedFunction.source?.kind != KtRealSourceElementKind) return
        getOutdatedDocumentationViolations(namedFunction) {
            getFunctionDeclarations(namedFunction)
        }.forEach { message ->
            reportFinding(namedFunction, message)
        }
    }

    private fun getClassDeclarations(
        regularClass: FirRegularClass,
        primaryConstructor: FirConstructor?,
        primaryCtorProperties: Map<String, FirProperty>,
    ): List<Declaration> {
        val constructorDeclarations = if (primaryConstructor != null) {
            getDeclarationsForValueParameters(primaryConstructor.valueParameters, primaryCtorProperties)
        } else {
            emptyList()
        }
        val typeParams = if (matchTypeParameters) {
            regularClass.typeParameters
                .filterIsInstance<FirTypeParameter>()
                .map { Declaration(it.name.asString(), DeclarationType.TYPED_PARAM) }
        } else {
            emptyList()
        }
        return typeParams + constructorDeclarations
    }

    private fun getFunctionDeclarations(namedFunction: FirNamedFunction): List<Declaration> {
        val typeParams = if (matchTypeParameters) {
            namedFunction.typeParameters.map { Declaration(it.name.asString(), DeclarationType.TYPED_PARAM) }
        } else {
            emptyList()
        }
        val valueParams = namedFunction.valueParameters.map { Declaration(it.name.asString(), DeclarationType.PARAM) }
        return typeParams + valueParams
    }

    private fun getDeclarationsForValueParameters(
        valueParameters: List<FirValueParameter>,
        primaryCtorProperties: Map<String, FirProperty>,
    ): List<Declaration> =
        valueParameters.mapNotNull { param ->
            val name = param.name.asString()
            val property = primaryCtorProperties[name]
            if (property?.isOverride == true) return@mapNotNull null
            val type = if (property != null && !property.isPrivate) {
                if (allowParamOnConstructorProperties) {
                    DeclarationType.ANY
                } else {
                    DeclarationType.PROPERTY
                }
            } else {
                DeclarationType.PARAM
            }
            Declaration(name, type)
        }

    private fun getDocDeclarations(doc: ParsedKDoc): List<Declaration> =
        doc.tags.flatMap(::processDocTag)

    private fun processDocTag(docTag: KDocTagModel): List<Declaration> {
        val declaration = docTag.subjectName?.let { subjectName ->
            when (docTag.knownTag) {
                KDocKnownTag.PARAM -> Declaration(subjectName, DeclarationType.PARAM)
                KDocKnownTag.PROPERTY -> Declaration(subjectName, DeclarationType.PROPERTY)
                else -> null
            }
        }
        return listOfNotNull(declaration) + findSwallowedDeclarations(docTag)
    }

    // KDocLexer treats a tag description consisting only of an inline code span (e.g. `@param x `[0, 1]``)
    // as continuing onto subsequent lines, swallowing following tags into the current tag's content
    private fun findSwallowedDeclarations(docTag: KDocTagModel): List<Declaration> {
        var inFencedCodeBlock = false
        return docTag.content
            .lineSequence()
            .map { it.trimStart().removePrefix("*").trim() }
            .mapNotNull { line ->
                if (line.startsWith("```")) {
                    inFencedCodeBlock = !inFencedCodeBlock
                    return@mapNotNull null
                }
                if (inFencedCodeBlock) return@mapNotNull null
                swallowedTagRegex.find(line)?.let { match ->
                    val (tagName, subjectName) = match.destructured
                    val type = if (tagName == "param") DeclarationType.PARAM else DeclarationType.PROPERTY
                    Declaration(subjectName, type)
                }
            }
            .toList()
    }

    private fun getOutdatedDocumentationViolations(
        element: FirDeclaration,
        overridePropertyNames: Set<String> = emptySet(),
        elementDeclarationsProvider: () -> List<Declaration>,
    ): List<String> {
        val doc = lightTree?.kdocFor(element) ?: return emptyList()
        val docDeclarations = getDocDeclarations(doc)
            .filterNot { it.name in overridePropertyNames }
        if (docDeclarations.isEmpty()) return emptyList()
        val elementDeclarations = elementDeclarationsProvider()
        return getDeclarationsMismatches(docDeclarations, elementDeclarations)
    }

    private fun isInternalOrPrivate(primaryConstructor: FirConstructor?): Boolean {
        primaryConstructor ?: return true
        return primaryConstructor.isInternal || primaryConstructor.isPrivate
    }

    private fun getDeclarationsMismatches(doc: List<Declaration>, element: List<Declaration>): List<String> {
        val docNames = doc.map { it.name }
        val elementNames = element.map { it.name }
        val (docWithMissingElement, docWithPresentElement) = doc.partition { it.name !in elementNames }
        val (elementWithMissingDoc, elementWithPresentDoc) = element.partition { it.name !in docNames }

        val missingElementReasons = docWithMissingElement.map {
            "@${it.type.displayName} ${it.name} doesn't have corresponding public declaration."
        }
        val missingDocReasons = if (exhaustive) {
            elementWithMissingDoc.map { "Documentation of ${it.name} is missing." }
        } else {
            emptyList()
        }

        val finalWarnings = missingElementReasons + missingDocReasons

        val zippedElements = if (matchDeclarationsOrder) {
            docWithPresentElement.zip(elementWithPresentDoc)
        } else {
            docWithPresentElement.sortedBy { it.name }.zip(elementWithPresentDoc.sortedBy { it.name })
        }

        return finalWarnings + if (
            !zippedElements.all { (docItr, elementItr) ->
                declarationNameMatches(docItr, elementItr)
            }
        ) {
            listOf("Documentation elements order is mismatched with declaration.")
        } else {
            zippedElements.mapNotNull { (docItr, elementItr) ->
                getDeclarationTypeMismatchMsgOrNull(docItr, elementItr)
            }
        }
    }

    private fun getDeclarationTypeMismatchMsgOrNull(doc: Declaration, element: Declaration): String? =
        if (
            element.type == DeclarationType.ANY ||
            DeclarationType.isTypeMatches(doc.type, element.type)
        ) {
            null
        } else {
            "@${doc.type.displayName} ${doc.name} type doesn't match corresponding " +
                "declaration of type ${element.type.displayName}."
        }

    private fun declarationNameMatches(doc: Declaration, element: Declaration): Boolean = element.name == doc.name

    private fun reportFinding(element: FirDeclaration, message: String) {
        report(
            Finding(
                Entity.atName(element, fileContext),
                message,
            ),
        )
    }

    /**
     * Named parameter or property extracted from a declaration or KDoc tag.
     */
    data class Declaration(val name: String, val type: DeclarationType)

    /**
     * Kind of documented declaration matched between KDoc tags and Kotlin signatures.
     */
    enum class DeclarationType {
        PARAM,
        TYPED_PARAM,
        PROPERTY,
        ANY,
        ;

        companion object {
            /**
             * Returns `true` if [docType] matches [elementType].
             */
            fun isTypeMatches(docType: DeclarationType, elementType: DeclarationType): Boolean =
                if (docType == PARAM) {
                    elementType == PARAM || elementType == TYPED_PARAM
                } else {
                    docType == elementType
                }
        }
    }
}

private val swallowedTagRegex = Regex("""^@(param|property)\s+\[?([^\s\[\]]+)]?""")
