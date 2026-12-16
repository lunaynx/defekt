package dev.defekt.rules

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.internal.DefaultRuleSetProvider
import dev.defekt.rules.comments.CommentSmellProvider
import dev.defekt.rules.complexity.ComplexityProvider
import dev.defekt.rules.coroutines.CoroutinesProvider
import dev.defekt.rules.emptyblocks.EmptyCodeProvider
import dev.defekt.rules.exceptions.ExceptionsProvider
import dev.defekt.rules.naming.NamingProvider
import dev.defekt.rules.performance.PerformanceProvider
import dev.defekt.rules.potentialbugs.PotentialBugProvider
import dev.defekt.rules.standardlibrary.StandardLibraryProvider
import dev.defekt.rules.style.StyleGuideProvider
import io.github.classgraph.ClassGraph
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

class RuleProviderSpec {

    @Test
    fun `checks whether all rules are called in the corresponding RuleSetProvider`() {
        val providers = ClassGraph()
            .enableClasspath()
            .enableClassInfo()
            .acceptPackages("dev.defekt.rules")
            .scan()
            .use { scanResult -> scanResult.getAllClassesImplementing(DefaultRuleSetProvider::class.java) }
            .map { classInfo ->
                Class.forName(classInfo.getName()).asSubclass(RuleSetProvider::class.java)
            }

        assertThat(providers).hasSize(ruleMap.size)

        providers.forEach { providerType ->
            val packageName = getRulesPackageNameForProvider(providerType)
            val provider = providerType.getDeclaredConstructor().newInstance()
            val rules = getRules(provider)
            val classNames = getClassNames(packageName)

            assertThat(packageName).matches(getPackageName(providerType))
            assertThat(classNames).withFailMessage("No rules found in $providerType").isNotEmpty

            classNames.forEach { className ->
                val rule = rules.singleOrNull { it.javaClass.simpleName == className }
                assertThat(rule)
                    .withFailMessage("Rule $className is not called in the corresponding RuleSetProvider $providerType")
                    .isNotNull()
            }
        }
    }
}

private val ruleMap: Map<Class<out DefaultRuleSetProvider>, String> = mapOf(
    CommentSmellProvider::class.java to "dev.defekt.rules.comments",
    ComplexityProvider::class.java to "dev.defekt.rules.complexity",
    EmptyCodeProvider::class.java to "dev.defekt.rules.emptyblocks",
    ExceptionsProvider::class.java to "dev.defekt.rules.exceptions",
    NamingProvider::class.java to "dev.defekt.rules.naming",
    PerformanceProvider::class.java to "dev.defekt.rules.performance",
    PotentialBugProvider::class.java to "dev.defekt.rules.potentialbugs",
    StandardLibraryProvider::class.java to "dev.defekt.rules.standardlibrary",
    StyleGuideProvider::class.java to "dev.defekt.rules.style",
    CoroutinesProvider::class.java to "dev.defekt.rules.coroutines",
)

private fun getRulesPackageNameForProvider(providerType: Class<out RuleSetProvider>): String {
    val packageName = ruleMap[providerType]
    assertThat(packageName)
        .withFailMessage("No rules package for provider of type $providerType was defined in the ruleMap")
        .isNotNull()
    return checkNotNull(packageName)
}

private fun getRules(ruleSetProvider: RuleSetProvider): List<Rule> {
    val ruleSet = ruleSetProvider.instance()
    val rules = ruleSet.rules.map { (_, provider) -> provider(Config.empty) }
    assertThat(rules).isNotEmpty
    return rules
}

private fun getClassNames(packageName: String): List<String> =
    ClassGraph()
        .enableClasspath()
        .enableClassInfo()
        .acceptPackages(packageName)
        .scan()
        .use { scanResult ->
            scanResult.getAllSubclasses(Rule::class.java)
                .filterNot { "Test" in it.name }
                .filter { !Modifier.isAbstract(it.modifiers) && !Modifier.isStatic(it.modifiers) }
                .map { it.simpleName }
        }

private fun getPackageName(clazz: Class<*>) = clazz.getName().substring(0, clazz.getName().lastIndexOf('.'))
