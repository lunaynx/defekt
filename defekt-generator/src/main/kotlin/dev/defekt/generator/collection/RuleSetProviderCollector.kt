package dev.defekt.generator.collection

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.internal.DefaultRuleSetProvider
import dev.defekt.generator.collection.exception.InvalidDocumentationException
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperTypeList
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.psiUtil.containingClass
import org.jetbrains.kotlin.psi.psiUtil.findDescendantOfType
import dev.defekt.api.Configuration as ConfigAnnotation
import dev.defekt.api.RuleSetProvider as ApiRuleSetProvider

/**
 * Extracted metadata for a [ApiRuleSetProvider] implementation.
 */
data class RuleSetProvider(
    val name: String,
    val description: String,
    val defaultActivationStatus: DefaultActivationStatus,
    val rules: List<String> = emptyList(),
    val configuration: List<Configuration> = emptyList(),
) {
    init {
        require(name.length > 1) { "Rule set name must be not empty or less than two symbols." }
    }
}

/**
 * Collects [RuleSetProvider] metadata from Kotlin source files.
 */
class RuleSetProviderCollector : Collector<RuleSetProvider> {
    override val items: MutableList<RuleSetProvider> = mutableListOf()

    override fun visit(file: KtFile) {
        val visitor = RuleSetProviderVisitor()
        file.accept(visitor)

        if (visitor.containsRuleSetProvider) {
            val _ = items.add(visitor.getRuleSetProvider())
        }
    }
}

private const val PROPERTY_RULE_SET_ID = "ruleSetId"

private val SUPPORTED_PROVIDERS = setOf(
    ApiRuleSetProvider::class.simpleName,
    DefaultRuleSetProvider::class.simpleName,
)

private class RuleSetProviderVisitor : KtTreeVisitorVoid() {
    var containsRuleSetProvider = false
    private var name: String = ""
    private var description: String = ""
    private var defaultActivationStatus: DefaultActivationStatus = Inactive
    private val ruleNames: MutableList<String> = mutableListOf()
    private val configurations = mutableListOf<Configuration>()

    fun getRuleSetProvider(): RuleSetProvider {
        if (name.isEmpty()) {
            throw InvalidDocumentationException("RuleSetProvider without name found.")
        }

        if (description.isEmpty()) {
            throw InvalidDocumentationException("Missing description for RuleSet $name.")
        }

        return RuleSetProvider(name, description, defaultActivationStatus, ruleNames, configurations)
    }

    override fun visitSuperTypeList(list: KtSuperTypeList) {
        if (!containsRuleSetProvider) {
            val superTypes = list.entries
                .mapNotNull { it.typeAsUserType?.referencedName }
                .toSet()
            containsRuleSetProvider = SUPPORTED_PROVIDERS.any { it in superTypes }
        }
        super.visitSuperTypeList(list)
    }

    override fun visitClass(ktClass: KtClass) {
        description = ktClass.docComment?.getDefaultSection()?.getContent()?.trim().orEmpty()
        if (ktClass.isAnnotatedWith(ActiveByDefault::class)) {
            defaultActivationStatus = Active(since = ktClass.firstAnnotationParameter(ActiveByDefault::class))
        }
        if (ktClass.hasConfigurationKDocTag()) {
            throw InvalidDocumentationException(
                "Configuration of rule set ${ktClass.name} is invalid. " +
                    "Rule set configuration via KDoc tag is no longer supported. " +
                    "Use rule set config delegate instead."
            )
        }
        super.visitClass(ktClass)
    }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        if (!containsRuleSetProvider) return

        if (
            property.hasModifier(KtTokens.OVERRIDE_KEYWORD) &&
            property.name != null &&
            property.name == PROPERTY_RULE_SET_ID
        ) {
            val argument = (property.initializer as? KtCallExpression)?.valueArguments
                ?.singleOrNull()
                ?.getArgumentExpression()
            name = (argument as? KtStringTemplateExpression)?.entries?.firstOrNull()?.text
                ?: throw InvalidDocumentationException(
                    "RuleSetProvider class " +
                        "${property.containingClass()?.name.orEmpty()} doesn't provide a ruleSetId."
                )
        }
        if (property.isAnnotatedWith(ConfigAnnotation::class)) {
            val defaultValue = toDefaultValue(
                name,
                checkNotNull(property.delegate?.expression as? KtCallExpression)
                    .valueArguments
                    .first()
                    .text
            )
            val _ = configurations.add(
                Configuration(
                    name = checkNotNull(property.name),
                    description = property.firstAnnotationParameter(ConfigAnnotation::class),
                    defaultValue = defaultValue,
                    deprecated = property.firstAnnotationParameterOrNull(Deprecated::class),
                )
            )
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)

        if (expression.calleeExpression?.text == "RuleSet") {
            val ruleCollectionExpression = expression.valueArguments
                .mapNotNull { it.getArgumentExpression() }
                .firstNotNullOfOrNull {
                    it.findDescendantOfType<KtNameReferenceExpression> { exp ->
                        exp.text == "listOf" || exp.text == "mapOf"
                    }?.parent as? KtCallExpression
                }
                ?: throw InvalidDocumentationException("RuleSetProvider $name doesn't provide list of rules.")

            val ruleArgumentNames = ruleCollectionExpression.valueArguments
                .mapNotNull { it.getArgumentExpression() }
                .mapNotNull { extractRuleReferenceName(it) }

            val _ = ruleNames.addAll(ruleArgumentNames)
        }
    }

    private fun extractRuleReferenceName(expression: KtExpression): String? {
        val unwrapped = when (expression) {
            is KtAnnotatedExpression -> expression.baseExpression ?: expression.lastChild
            is KtBinaryExpression -> expression.right
            else -> expression
        }
        val callableRef = unwrapped as? KtCallableReferenceExpression ?: return null
        return callableRef.callableReference.getReferencedName()
    }

    companion object {
        private fun toDefaultValue(providerName: String, defaultValueText: String): DefaultValue =
            createDefaultValueIfLiteral(defaultValueText)
                ?: throw InvalidDocumentationException(
                    "Unsupported default value format '$defaultValueText' " +
                        "in $providerName. Please use a Boolean, Int or String literal instead."
                )
    }
}
