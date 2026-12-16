# Migrating from detekt to defekt

This guide covers migrating a project or custom rule library from **detekt** (1.x or 2.0 alpha) to **defekt** (`dev.defekt`).

defekt is a Kotlin 2.5.0 compiler plugin that runs static analysis directly inside `kotlinc` using K2 FIR and LightTree. Moving analysis into the compiler removes duplicate parsing, makes type resolution always available, and surfaces findings as native Kotlin compiler diagnostics.

## Part 1: Gradle and configuration migration

### 1. Update the Gradle plugin and DSL

Replace the detekt Gradle plugin ID (`dev.detekt` or `io.gitlab.arturbosch.detekt`) with `dev.defekt`, rename `detekt { ... }` to `defekt { ... }`, and rename `detektPlugins` to `defektPlugins`.

**Before (detekt):**

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("dev.detekt") version "2.0.0-alpha.8"
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(file("config/detekt/detekt.yml"))
    baseline = file("config/detekt/baseline.xml")
}

tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    reports {
        sarif.required.set(true)
    }
}

dependencies {
    detektPlugins("dev.detekt:detekt-rules-libraries:2.0.0-alpha.8")
    detektPlugins("com.example:my-detekt-rules:1.0.0")
}
```

**After (defekt):**

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("dev.defekt") version "0.1.0-alpha.1"
}

defekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(file("config/defekt/defekt.yml"))
    baseline = layout.projectDirectory.file("config/defekt/baseline.xml")
    sarifReport = layout.buildDirectory.file("reports/defekt/defekt.sarif")
}

dependencies {
    defektPlugins("dev.defekt:defekt-rules-libraries:0.1.0-alpha.1")
    defektPlugins("com.example:my-defekt-rules:1.0.0")
}
```

### 2. Task name mapping

| detekt task | defekt equivalent | Notes |
| --- | --- | --- |
| `detekt`, `detektMain`, `detektTest`, `detektMetadataMain` | Kotlin compile tasks (`compileKotlin`, etc.) | Analysis runs directly inside `kotlinc`. There is no separate analysis task. |
| `detektBaseline` / `detektBaselineMain` | `defektBaseline` | Reads findings emitted by the compiler to `build/defekt/<target>/<compilation>/findings/` and updates `config/defekt/baseline.xml` (or `defekt.baseline`). |
| `detektGenerateConfig` | `defektGenerateConfig` | Writes the starter YAML config to `config/defekt/defekt.yml`. |
| Report block on `Detekt` task | `defektSarifReport` | Renders a SARIF 2.1.0 report from compiler findings to `build/reports/defekt/defekt.sarif` (or `defekt.sarifReport`). |
| `dev.detekt.gradle.report.ReportMergeTask` | `dev.defekt.gradle.report.ReportMergeTask` | Merges per-subproject SARIF files into one report. |

### 3. Removed concepts

The following detekt features are intentionally absent in defekt:

- **No Light / "type resolution off" mode.** K2 FIR type resolution is always active inside `kotlinc`.
- **No post-compilation analysis tasks.** `detekt`, `detektMain`, and `detektTest` tasks no longer exist. Running compilation runs defekt across JVM, Android, Kotlin Multiplatform, JS, Wasm, and Native targets.
- **No standalone CLI (`detekt-cli`).** Pass compiler plugin options directly to `kotlinc` via `-P plugin:dev.defekt:<option>=<value>` when not using Gradle.
- **No `ktlint` wrapper or autocorrect (`detekt-rules-ktlint-wrapper` / `detekt-formatting`).** Use a dedicated formatter such as `ktlint` or `ktfmt` alongside defekt.
- **No HTML, Markdown, or Checkstyle report formats.** Compiler diagnostics are the primary output, supplemented by SARIF 2.1.0 (`defektSarifReport`) for code scanning platforms.

### 4. Default severity changed from Error to Warning

detekt fails builds by default on findings. defekt follows Error Prone's model: rules report as compiler **warnings** by default, and you explicitly promote high-signal rules or rule sets to compiler **errors**.

Severity resolution follows this precedence (highest first):

1. Gradle DSL / compiler plugin CLI overrides (`error`, `warning`, `info`)
2. Rule-level `severity` in `defekt.yml`
3. Rule-set-level `severity` in `defekt.yml`
4. Default (`Warning`)

Then `allErrors = true` promotes all active rules to `Error`, and `ignoreFailures = true` downgrades `Error` to `Warning`.

Choose whichever mechanism fits your build:

**In `defekt.yml`:**

```yaml
potential-bugs:
  severity: error
  UnsafeCast:
    severity: warning
```

**In Gradle DSL (`DefektExtension`):**

```kotlin
defekt {
    // Promote individual rules or whole rule sets to errors
    error("ExplicitGarbageCollectionCall", "potential-bugs")

    // Or promote every active rule to an error
    allErrors = true
}
```

**Via `kotlinc` native flags:**

Every active rule registers a compiler diagnostic named after its uppercase `RuleName` (`RuleName.diagnosticName`). You can promote rules with Kotlin's native `-Xwarning-level` flag or fail on all compiler warnings with `-Werror`:

```kotlin
kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xwarning-level=EXPLICITGARBAGECOLLECTIONCALL:error")
        // Or treat all warnings (including defekt warnings) as errors:
        // allWarningsAsErrors = true
    }
}
```

### 5. Baseline workflow

Existing detekt `<SmellBaseline>` XML files keep the same format, though signature formats changed where FIR signatures differ from PSI signatures. Regenerate your baseline after migrating:

```bash
./gradlew defektBaseline
```

`defektBaseline` depends on your Kotlin compile tasks, reads the recorded findings under `build/defekt/<target>/<compilation>/findings/`, preserves `<ManuallySuppressedIssues>`, and updates `<CurrentIssues>` without running a second analysis pass.

If you have promoted rules to compiler errors and compilation fails before `defektBaseline` can run, pass `-Pdefekt.ignoreFailures=true` (or temporarily set `ignoreFailures = true` in `defekt { ... }`):

```bash
./gradlew defektBaseline -Pdefekt.ignoreFailures=true
```

`ignoreFailures` downgrades defekt errors to warnings during compilation so all findings are recorded and written into the baseline.

### 6. `@Suppress` compatibility

You do not need to rewrite existing detekt suppressions immediately. defekt accepts all of these forms in `@Suppress` and `@SuppressWarnings`:

- `@Suppress("RuleName")` or `@Suppress("RULENAME")`
- `@Suppress("defekt.RuleName")` and `@Suppress("defekt:RuleName")`
- `@Suppress("detekt.RuleName")` and `@Suppress("detekt:RuleName")`
- Rule-set-qualified names (such as `@Suppress("potential-bugs.RuleName")`, `@Suppress("defekt.potential-bugs.RuleName")`, or `@Suppress("detekt.potential-bugs.RuleName")`)
- Whole rule set names (such as `@Suppress("potential-bugs")`)
- Rule aliases declared via `@Alias` or YAML `aliases`

`ignoreAnnotated` and `ignoreFunction` in `defekt.yml` continue to work via `defekt-suppressors`.

---

## Part 2: Custom rule migration

### 1. Dependencies and service registration

Update your custom rule module's `build.gradle.kts` from `dev.detekt` artifacts to `dev.defekt`:

```kotlin
dependencies {
    compileOnly("dev.defekt:defekt-api:0.1.0-alpha.1")
    // Optional: FIR and LightTree helpers (brings defekt-api transitively)
    implementation("dev.defekt:defekt-fir-utils:0.1.0-alpha.1")

    testImplementation("dev.defekt:defekt-test:0.1.0-alpha.1")
    testImplementation("dev.defekt:defekt-test-assertj:0.1.0-alpha.1")
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
}
```

`defekt-api` exposes `kotlin-compiler-embeddable` as `compileOnlyApi`, so FIR types (`FirSession`, `FirElement`, `ConeKotlinType`, etc.) are available at compile time and supplied by `kotlinc` at runtime.

Update your `ServiceLoader` file path:

- Old: `src/main/resources/META-INF/services/dev.detekt.api.RuleSetProvider`
- New: `src/main/resources/META-INF/services/dev.defekt.api.RuleSetProvider`

### 2. What stays the same under `dev.defekt.api`

The core rule metadata, configuration, and extension model stays familiar under the `dev.defekt.api` package:

- `Rule`, `RuleName`, `RuleSet`, `RuleSetId`, `RuleSetProvider`
- `Config`, `config(...)`, `configWithFallback(...)`, `ValueWithReason`, `ValuesWithReason`
- `@Configuration`, `@ActiveByDefault`, `@Alias`
- `Finding`, `Entity`, `Location`, `SourceLocation`, `TextLocation`, `Severity`
- `Suppressor`, `ConfigValidator`, `Notification`

`RuleSetProvider` registration looks nearly identical:

```kotlin
package com.example.rules

import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider

class MyRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("my-rules")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::ForbidSystemGc,
            ),
        )
}
```

### 3. Visitor and type resolution: PSI + Analysis API to K2 FIR

In detekt, `Rule` extended `KtTreeVisitorVoid` (PSI), required implementing `RequiresAnalysisApi`, and wrapped semantic lookups in `analyze(element) { ... }`.

In defekt:
- `Rule` extends `org.jetbrains.kotlin.fir.visitors.FirVisitorVoid`.
- `RequiresAnalysisApi` is gone because K2 FIR resolution is always active.
- Every rule gets these protected properties while `visitFile(context)` runs:
  - `fileContext: DefektFileContext`
  - `session: FirSession`
  - `currentFile: FirFile`
  - `languageVersionSettings: LanguageVersionSettings`
  - `lightTree: LightTreeContext?`
- Override `mppCheckerKind` (default `MppCheckerKind.Common`) if a rule should only run in platform compilations (`MppCheckerKind.Platform`).
- Always call `super.visitXxx(...)` in overridden `FirVisitorVoid` methods so child FIR nodes continue to be visited.

Common PSI-to-FIR node equivalents:

| detekt (PSI) | defekt (K2 FIR) |
| --- | --- |
| `KtCallExpression` | `FirFunctionCall` (`visitFunctionCall`) |
| `KtNamedFunction` | `FirNamedFunction` (`visitNamedFunction`) |
| `KtProperty` | `FirProperty` (`visitProperty`) |
| `KtClass` / `KtObjectDeclaration` | `FirRegularClass` (`visitRegularClass`) |
| `KtParameter` | `FirValueParameter` (`visitValueParameter`) |
| `KtBinaryExpression` (`==`, `===`) | `FirEqualityOperatorCall` (`visitEqualityOperatorCall`) |
| `KtIfExpression` / `KtWhenExpression` | `FirWhenExpression` (`visitWhenExpression`, distinguish with `isIfExpression` / `isWhenExpression`) |
| `KtForExpression` / `KtWhileExpression` | `FirWhileLoop` (`visitWhileLoop`, distinguish with `isForLoop` / `isWhileLoop`) |
| `KaType` (inside `analyze { ... }`) | `ConeKotlinType` (via `expression.resolvedType` or `typeRef.coneTypeOrNull`) |

#### Side-by-side rule migration example

**Before (detekt PSI + Analysis API):**

```kotlin
package com.example.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.psi.KtCallExpression

class ForbidSystemGc(config: Config) :
    Rule(config, "Avoid calling System.gc() directly."),
    RequiresAnalysisApi {

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val fqName = analyze(expression) {
            expression.resolveToCall()
                ?.singleFunctionCallOrNull()
                ?.symbol
                ?.callableId
                ?.asSingleFqName()
                ?.asString()
        }
        if (fqName == "java.lang.System.gc") {
            report(Finding(Entity.from(expression), "Do not call System.gc()."))
        }
    }
}
```

**After (defekt K2 FIR):**

```kotlin
package com.example.rules

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isCallTo
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

class ForbidSystemGc(config: Config) :
    Rule(config, "Avoid calling System.gc() directly.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        if (functionCall.isCallTo("java.lang.System.gc")) {
            report(functionCall, "Do not call System.gc().")
        }
    }
}
```

### 4. Reporting findings and creating `Entity` instances

In detekt, `Entity.from(ktElement)` and `Entity.atName(ktNamedDeclaration)` took only a PSI node. In defekt, `Entity` factories take `fileContext` so they can compute line/column locations and baseline signatures from `KtSourceElement` and LightTree:

| detekt | defekt |
| --- | --- |
| `report(Finding(Entity.from(ktElement), message))` | `report(element, message)` or `report(Finding(Entity.from(element, fileContext), message))` |
| `report(Finding(Entity.atName(ktNamedDeclaration), message))` | `report(Finding(Entity.atName(declaration, fileContext), message))` |
| PSI leaf or comment reporting | `report(source, message)` (`KtSourceElement`) or `report(node, message)` (`LighterASTNode`) |

Example targeting a declaration's identifier name:

```kotlin
override fun visitNamedFunction(namedFunction: FirNamedFunction) {
    super.visitNamedFunction(namedFunction)
    if (namedFunction.name.asString().startsWith("tmp")) {
        report(
            Finding(
                Entity.atName(namedFunction, fileContext),
                "Rename temporary function '${namedFunction.name.asString()}'.",
            )
        )
    }
}
```

### 5. Utility library: `detekt-psi-utils` to `defekt-fir-utils`

Replace `detekt-psi-utils` imports with `dev.defekt.fir.utils`:

| Module file | Key helpers |
| --- | --- |
| `FirTypeUtils` | `isNullable(session)`, `isMarkedNullable`, `isFlexible`, `hasFlexibleNullability`, `unwrappedType`, `classId`, `fqName`, `typeArgumentList()`, `isSubtypeOf(...)`, `isUnit(session)`, `isNothing(session)`, `isAny(session)`, `isString(session)`, `isBoolean(session)`, `isChar(session)`, `isPrimitive(session)`, `isPrimitiveNumber(session)`, `isCollection(session)`, `isMutableCollection(session)`, `isIterable(session)`, `isSequence(session)`, `isMap(session)`, `isFunctionType(session)`, `isSuspendFunctionType(session)`, `isThrowable(session)`, `isException(session)`, `isCoroutineScope(session)`, `isJob(session)`, `isDeferred(session)`, `isFlow(session)` |
| `FirCallUtils` | `resolvedCallableSymbol()`, `calleeSymbol()`, `fqName()`, `isCallTo(fqName)`, `isCallTo(classId, name)`, `argumentListExpressions()`, `resolvedArgumentMapping()`, `isUsedAsExpression(parent)` |
| `FirDeclarationUtils` | Modifier properties (`isOverride`, `isAbstract`, `isOpen`, `isFinal`, `isData`, `isInline`, `isValue`, `isSuspend`, `isCompanion`, `isOperator`, etc.), `isPublicApi(languageVersionSettings)`, `annotationsWithFqNames(session)`, `hasAnnotation(fqName, session)`, `isAllowedExceptionName(regex)` |
| `FirExpressionUtils` | `isNumericLiteral`, `isBooleanLiteral`, `isNullLiteral`, `isStringLiteral`, `isCharLiteral`, `literalValueOrNull`, `isStringTemplate`, `stringTemplateEntries`, `isSafeCall`, `isNotNullAssertion`, `isElvis`, `isLogicalOperator`, `isLogicalAnd`, `isLogicalOr`, `isEqualityOperator`, `isReferentialEquality`, `isComparisonOperator`, `isIfExpression`, `isWhenExpression`, `isForLoop`, `isWhileLoop`, `isDoWhileLoop`, `isTryExpression`, `isReturnExpression`, `isThrowExpression`, `isLambdaExpression`, `isObjectLiteralExpression` |
| `KDocParser` | `parseKDoc(rawText)`, `lightTree.kdocFor(element)`, `lightTree.allKDocs()`, `lightTree.comments()` |
| `LightTreeUtils` | `sourceTextOf(element)`, `modifierList(node)`, `hasModifier(node, tokenType)`, `visibilityModifier(node)`, `isCommentNode(node)`, `isWhitespaceOrComment(node)`, `commentsIn(node)`, `hasComments(node)`, `leafNodes(node)`, `textWithoutComments(node)`, `lineRange(node)` |
| `FirAnnotationExcluder` | Matches excluded annotation globs against `FirAnnotationContainer`, plus `findEnclosingElements(root, target)` |
| `FirFunctionMatcher` | `FirFunctionMatcher.fromFunctionSignature(...)`, `match(function, session)`, `match(symbol, session)` |

For syntax-level inspection (comments, KDoc, exact source slices, or modifier tokens), use `lightTree` on `Rule`. Note that `lightTree` is nullable (`LightTreeContext?`) in case the compiler runs without LightTree.

### 6. Unit testing: unified `Rule.lint(...)`

In detekt, tests had to choose between `rule.lint(code)` (syntax only) and `@KotlinCoreEnvironmentTest` + `rule.lintWithContext(env, code)` (with type resolution).

In defekt, there is only one entry point: `dev.defekt.test.lint`. It always compiles your snippet in-process with full K2 FIR resolution, supports additional Kotlin `dependencies` and `javaSources`, and honors `@Suppress` annotations just like `kotlinc`. No `@KotlinCoreEnvironmentTest` annotation or environment parameter is needed.

**Before (detekt):**

```kotlin
import dev.detekt.api.Config
import dev.detekt.test.assertj.assertThat
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ForbidSystemGcSpec(private val env: KotlinEnvironmentContainer) {
    @Test
    fun `reports System gc call`() {
        val code = """
            fun trigger() {
                System.gc()
            }
        """.trimIndent()
        val findings = ForbidSystemGc(Config.empty).lintWithContext(env, code)
        assertThat(findings).singleElement()
            .hasMessage("Do not call System.gc().")
            .hasStartSourceLocation(2, 5)
    }
}
```

**After (defekt):**

```kotlin
import dev.defekt.api.Config
import dev.defekt.test.TestConfig
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class ForbidSystemGcSpec {
    @Test
    fun `reports System gc call`() {
        val code = """
            fun trigger() {
                System.gc()
            }
        """.trimIndent()
        val findings = ForbidSystemGc(Config.empty).lint(code)
        assertThat(findings).singleElement()
            .hasMessage("Do not call System.gc().")
            .hasStartSourceLocation(2, 5)
    }

    @Test
    fun `supports multi-file and Java dependencies`() {
        val findings = ForbidSystemGc(TestConfig()).lint(
            """
                fun trigger() {
                    Helper.run()
                    System.gc()
                }
            """.trimIndent(),
            // Extra Kotlin dependency files
            """
                object Helper { fun run() {} }
            """.trimIndent(),
            // Optional Java source files (filename -> source)
            javaSources = mapOf(
                "Sample.java" to "public class Sample {}",
            ),
        )
        assertThat(findings).hasSize(1)
    }
}
```

`dev.defekt.test.assertj.assertThat` provides `hasMessage`, `hasStartSourceLocation`, `hasEndSourceLocation`, `hasTextLocation`, and `noSuppress` on `FindingAssert`.
