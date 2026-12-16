package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.fir.FirPackageDirective
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.name.FqName

/**
 * Reports when the file location does not match the declared package.
 */
@ActiveByDefault(since = "1.21.0")
@Alias("PackageDirectoryMismatch")
class InvalidPackageDeclaration(config: Config) :
    Rule(config, "Kotlin source files should be stored in the directory corresponding to its package statement.") {

    @Configuration("if specified this part of the package structure is ignored")
    private val rootPackage: String by config("")

    @Configuration("requires the declaration to start with the specified rootPackage")
    private val requireRootInDeclaration: Boolean by config(false)

    override fun visitFile(file: FirFile) {
        val directive = file.packageDirective
        val packageName = directive.packageFqName
        if (!packageName.isRoot) {
            val rootPackageName = FqName(rootPackage)
            if (requireRootInDeclaration && !packageName.startsWith(rootPackageName)) {
                directive.reportInvalidPackageDeclaration("The package declaration is missing the root package")
                return
            }

            val normalizedFilePath = fileContext.path.toAbsolutePath().parent?.toNormalizedForm().orEmpty()
            val expectedPath = packageName.withoutPrefix(rootPackageName).toNormalizedForm()

            val isInRootPackage = expectedPath.isEmpty()
            if (!isInRootPackage &&
                normalizedFilePath != expectedPath &&
                !normalizedFilePath.endsWith("|$expectedPath")
            ) {
                directive.reportInvalidPackageDeclaration(
                    "The package declaration does not match the actual file location.",
                )
            }
        }
    }

    private fun FirPackageDirective.reportInvalidPackageDeclaration(message: String) {
        report(Finding(Entity.from(this, fileContext), message))
    }

    private fun <T> Iterable<T>.toNormalizedForm(): String = joinToString("|")

    private fun FqName.withoutPrefix(prefix: FqName): List<String> {
        val dropCount = if (startsWith(prefix)) prefix.pathSegments().size else 0
        return pathSegments()
            .drop(dropCount)
            .map { segmentName -> segmentName.asString() }
    }
}
