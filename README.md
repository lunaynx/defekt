# defekt

**defekt** (`dev.defekt`) is a Kotlin 2.5.0 compiler plugin for static code analysis, inspired by [Error Prone](https://errorprone.info/) for Java. It is forked and re-architected from [detekt](https://github.com/detekt/detekt) to run directly inside `kotlinc` on Kotlin's K2 FIR and LightTree representations.

- Repository: [https://github.com/lunaynx/defekt](https://github.com/lunaynx/defekt)
- Migration guide: [MIGRATION.md](MIGRATION.md)
- License: [Apache License 2.0](LICENSE)

## Why a compiler plugin

Traditional post-compilation analyzers re-parse your source files, spin up a second compiler frontend, and run as a separate Gradle task. **defekt** hooks into `kotlinc`'s FIR checker pipeline during normal compilation:

- **Always-on type resolution.** Every rule has access to `FirSession`, resolved `ConeKotlinType`s, callable symbols, and LightTree syntax in a single pass, with zero post-compilation analysis step.
- **All Kotlin targets.** Powered by `KotlinCompilerPluginSupportPlugin`, defekt works across JVM, Android, Kotlin Multiplatform, JS, Wasm, and Native compilations.
- **Error Prone severity model.** Rules report as compiler warnings by default. Promote individual rules or whole rule sets to compiler errors through YAML, Gradle DSL, compiler plugin options, or native Kotlin flags.
- **Native `@Suppress` support.** Suppress findings with standard `@Suppress("RuleName")`, plus `defekt.*` and `detekt.*` prefixes, rule aliases, `@SuppressWarnings`, and configurable `ignoreAnnotated` / `ignoreFunction` suppressors.
- **Built-in rule sets.** Ships with 12 rule sets (`comments`, `complexity`, `coroutines`, `empty-blocks`, `exceptions`, `naming`, `performance`, `potential-bugs`, `standard-library`, `style`, `libraries`, and `ruleauthors`). Formatting wrappers such as `ktlint` and autocorrect are explicit non-goals.
- **Baselines and SARIF from compiler output.** Baseline filtering runs inside the compiler. Separate Gradle tasks (`defektBaseline`, `defektSarifReport`, and `defektGenerateConfig`) consume findings written by the compiler without re-running analysis.
- **Custom rules via `ServiceLoader`.** Load third-party rule jars onto the compiler plugin classpath with `defektPlugins(...)` by implementing `dev.defekt.api.RuleSetProvider`.

## Kotlin version policy

defekt targets only the latest stable Kotlin release (currently **Kotlin 2.5.0**). Because defekt hooks directly into Kotlin's K2 FIR compiler APIs, each defekt release tracks the current Kotlin version rather than maintaining backward-compatibility shims for older compilers.

## Quick start with Gradle

Apply the `dev.defekt` Gradle plugin alongside any Kotlin plugin (JVM, Android, Multiplatform, JS, Wasm, or Native):

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("dev.defekt") version "0.1.0-alpha.1"
}

repositories {
    mavenCentral()
}

defekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(file("config/defekt/defekt.yml"))
    baseline = layout.projectDirectory.file("config/defekt/baseline.xml")

    // Promote specific rules or rule sets to compiler errors
    error("ExplicitGarbageCollectionCall", "potential-bugs")
    warning("TooManyFunctions")
    info("MagicNumber")
    disable("MaxLineLength")
}
```

Once applied, normal Kotlin compilation tasks (such as `./gradlew compileKotlin`) run defekt automatically and surface findings directly as compiler diagnostics.

### Full Gradle DSL reference

All properties on `defekt { ... }` (`dev.defekt.gradle.DefektExtension`):

| Property / method | Default | Description |
| --- | --- | --- |
| `enabled` | `true` | Enables or disables defekt for Kotlin compilations in the project. |
| `config` | empty | One or more YAML configuration files passed to the compiler plugin. |
| `buildUponDefaultConfig` | `true` | Layers user YAML config files on top of defekt's default configuration. |
| `allRules` | `false` | Enables all non-deprecated rules unless explicitly disabled. |
| `baseline` | unset | XML baseline file used to suppress known findings during compilation. |
| `error(vararg rules)` / `errors` | empty | Promotes the given rules or rule sets to compiler errors. |
| `warning(vararg rules)` / `warnings` | empty | Forces the given rules or rule sets to compiler warnings. |
| `info(vararg rules)` / `infos` | empty | Sets the given rules or rule sets to compiler info diagnostics. |
| `disable(vararg rules)` / `disabled` | empty | Disables the given rules or rule sets. |
| `allErrors` | `false` | Promotes all active rules to compiler errors. |
| `ignoreFailures` | `false` (or `-Pdefekt.ignoreFailures=true`) | Downgrades defekt compiler errors to warnings so compilation can succeed. |
| `basePath` | project directory | Base directory used to relativize source paths in findings and reports. |
| `sarifReport` | `build/reports/defekt/defekt.sarif` | Output path for the `defektSarifReport` task. |
| `debug` | `false` | Enables verbose debug logging in the compiler plugin. |

### Gradle tasks

| Task | Description |
| --- | --- |
| `./gradlew defektGenerateConfig` | Generates a starter configuration file at `config/defekt/defekt.yml`. |
| `./gradlew defektBaseline` | Generates or updates `config/defekt/baseline.xml` (or `defekt.baseline`) from compiler findings written to `build/defekt/<target>/<compilation>/findings/`. |
| `./gradlew defektSarifReport` | Renders a SARIF 2.1.0 report from compiler findings to `build/reports/defekt/defekt.sarif` (or `defekt.sarifReport`). |

If promoted error rules prevent compilation while updating a baseline, pass `-Pdefekt.ignoreFailures=true`:

```bash
./gradlew defektBaseline -Pdefekt.ignoreFailures=true
```

In multi-project builds, you can merge per-subproject SARIF files using `dev.defekt.gradle.report.ReportMergeTask`.

## Severity promotion

defekt resolves each rule's severity in this order (highest precedence first):

1. Gradle DSL or compiler plugin CLI overrides (`error`, `warning`, `info`)
2. Rule-level `severity` in `defekt.yml`
3. Rule-set-level `severity` in `defekt.yml`
4. Default severity (`Warning`)

After that, `allErrors = true` promotes all active rules to `Error`, and `ignoreFailures = true` downgrades `Error` to `Warning`.

You can promote rules in four ways:

1. **YAML configuration (`defekt.yml`):**
   ```yaml
   potential-bugs:
     severity: error
     ImplicitDefaultLocale:
       severity: warning
   ```
2. **Gradle DSL:**
   ```kotlin
   defekt {
       error("ExplicitGarbageCollectionCall", "potential-bugs")
   }
   ```
3. **Compiler plugin CLI options (`kotlinc`):**
   ```bash
   kotlinc -Xplugin=defekt-compiler-plugin.jar \
     -P plugin:dev.defekt:config=/path/to/defekt.yml \
     -P plugin:dev.defekt:error=ExplicitGarbageCollectionCall \
     -P plugin:dev.defekt:allErrors=false
   ```
4. **Native Kotlin compiler flags:**
   Every active rule registers a dynamic compiler diagnostic named after its uppercase `RuleName` (for example, `EXPLICITGARBAGECOLLECTIONCALL`). Standard Kotlin flags work out of the box:
   ```kotlin
   kotlin {
       compilerOptions {
           freeCompilerArgs.add("-Xwarning-level=EXPLICITGARBAGECOLLECTIONCALL:error")
           // Or fail on all warnings:
           // allWarningsAsErrors = true
       }
   }
   ```

### Compiler plugin CLI options

When invoking `kotlinc` directly, pass options with `-P plugin:dev.defekt:<option>=<value>`:

`enabled`, `config` (repeatable), `buildUponDefaultConfig`, `allRules`, `baseline`, `findingsDir`, `basePath`, `error` (repeatable), `warning` (repeatable), `info` (repeatable), `disable` (repeatable), `allErrors`, `ignoreFailures`, and `debug`.

## Suppressing findings

defekt honors standard Kotlin `@Suppress` and Java `@SuppressWarnings` annotations at the file, declaration, and expression level:

```kotlin
@Suppress("ExplicitGarbageCollectionCall")
fun triggerGc() {
    System.gc()
}
```

Accepted suppression names include:
- The rule name (`"ExplicitGarbageCollectionCall"` or uppercase `"EXPLICITGARBAGECOLLECTIONCALL"`)
- Prefixed names (`"defekt.ExplicitGarbageCollectionCall"`, `"defekt:ExplicitGarbageCollectionCall"`, `"detekt.ExplicitGarbageCollectionCall"`, `"detekt:ExplicitGarbageCollectionCall"`)
- Rule set names (such as `"potential-bugs"` or `"defekt.potential-bugs"`)
- Rule aliases declared via `@Alias` or `aliases` in `defekt.yml`
- Compiler-wide names (`"ALL"`, `"WARNINGS"`, `"ERRORS"`, `"INFOS"`)

You can also suppress findings across annotated code or matching functions in `defekt.yml` using `ignoreAnnotated` and `ignoreFunction`.

## Built-in rule sets

defekt includes 12 rule sets:

| Rule set ID | Focus |
| --- | --- |
| `comments` | KDoc and comment hygiene |
| `complexity` | Cyclomatic complexity, cognitive complexity, and size limits |
| `coroutines` | Kotlin coroutines and Flow correctness |
| `empty-blocks` | Empty code blocks |
| `exceptions` | Exception handling pitfalls |
| `naming` | Naming conventions for declarations and packages |
| `performance` | Allocation and runtime performance traps |
| `potential-bugs` | Likely runtime bugs and unsafe patterns |
| `standard-library` | Kotlin standard library usage |
| `style` | Idiomatic Kotlin style checks |
| `libraries` | Library API and binary-compatibility rules (extra rule set) |
| `ruleauthors` | Rules for authoring custom defekt rules (extra rule set) |

## Adding extra and custom rule sets

Add extra rule set jars or your own custom rule jars with the `defektPlugins` configuration. The Gradle plugin wires `defektPlugins` onto every Kotlin compiler plugin classpath automatically:

```kotlin
dependencies {
    defektPlugins("dev.defekt:defekt-rules-libraries:0.1.0-alpha.1")
    defektPlugins("dev.defekt:defekt-rules-ruleauthors:0.1.0-alpha.1")
    defektPlugins("com.example:my-custom-defekt-rules:1.0.0")
}
```

Custom rule jars are discovered via `java.util.ServiceLoader` using `META-INF/services/dev.defekt.api.RuleSetProvider`. See [MIGRATION.md](MIGRATION.md) for a walkthrough of authoring and migrating custom FIR rules.

## Building from source

JDK 17+ is required (Gradle toolchains provision the compiler JDK automatically via Foojay).

```bash
./gradlew check
```

## License and origin

defekt is licensed under the [Apache License 2.0](LICENSE). It is a fork of [detekt](https://github.com/detekt/detekt), re-architected as a native Kotlin K2 compiler plugin at [https://github.com/lunaynx/defekt](https://github.com/lunaynx/defekt).
