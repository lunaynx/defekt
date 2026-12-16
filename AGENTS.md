# AGENTS.md - AI Coding Agent Guidelines for defekt

> **CRITICAL — Pull Request Target Policy**
>
> **All pull requests MUST target the fork (`https://github.com/lunaynx/defekt`) and NEVER upstream `detekt/detekt`, unless Luna explicitly requests otherwise.**
> Never open PRs, issues, comments, or push branches to `detekt/detekt`.

This document provides guidance for AI coding agents working on the **defekt** (`dev.defekt`) codebase.

## Project Overview

**defekt** is a Kotlin 2.5.0 compiler plugin for static code analysis (inspired by Error Prone for Java, forked and re-architected from detekt). It provides:
- Native K2 FIR + LightTree analysis running directly inside `kotlinc` with always-on type resolution
- Compiler-native warning/error reporting (including per-rule severity promotion, `-Werror`, and native `@Suppress`)
- Built-in rule sets covering bugs, complexity, coroutines, comments, empty blocks, exceptions, naming, performance, standard library, style, libraries, and rule authors
- YAML configuration (`defekt.yml`) and XML baseline filtering during compilation, plus a Gradle `defektBaseline` task that generates/updates baselines from compiler output
- Optional SARIF reporting and custom rule jars loaded onto the compiler plugin classpath
- Non-goals: no `ktlint` wrapper/autocorrect, no "type resolution off" (Light) mode, and no standalone post-compilation CLI pass

## Development Environment

### Prerequisites
- JDK 17+ target (Gradle toolchain provisions JDK 27 for compilation via Foojay)
- Gradle wrapper (`./gradlew`, Gradle 9.9.4)
- Kotlin 2.5.0 (`kotlin-compiler-embeddable` and `kotlin-gradle-plugin-api`)

### Verification Commands
```bash
# Build and test included modules
./gradlew check

# Build and test a specific module
./gradlew :defekt-utils:check

# Build the Gradle plugin composite build (once enabled)
./gradlew -pdefekt-gradle-plugin check

# Generate default config and deprecation metadata (when modifying rules)
./gradlew generateDefaultDefektConfig generateDeprecationList
```

## Project Structure

Key modules:
- `defekt-api/` - Public API for rules, rule sets, configuration, findings, and extensions
- `defekt-fir-utils/` - Shared FIR and LightTree utilities for rules
- `defekt-metrics/` - Code metrics (cyclomatic complexity, cognitive complexity, LOC)
- `defekt-suppressors/` - Rule suppressors (`ignoreAnnotated`, `ignoreFunction`)
- `defekt-utils/` - Shared path, YAML, resource, and markdown utilities
- `defekt-core/` - Configuration loading/validation, baseline XML, and core rule execution
- `defekt-compiler-plugin/` - Kotlin 2.5.0 compiler plugin (`CompilerPluginRegistrar`, `CommandLineProcessor`, FIR checkers, dynamic diagnostic factories)
- `defekt-gradle-plugin/` - Gradle `KotlinCompilerPluginSupportPlugin` composite build (`defekt` DSL, `defektBaseline`, `defektGenerateConfig`, `ReportMergeTask`)
- `defekt-generator/` - Documentation and default configuration generator
- `defekt-report-sarif/` - SARIF report renderer
- `defekt-rules/` & `defekt-rules-*/` - Built-in rule implementations by category
- `defekt-test/`, `defekt-test-assertj/`, `defekt-test-utils/` - In-process FIR test harness and assertions

## Code Conventions

- Follow [Kotlin coding conventions](https://kotlinlang.org/docs/reference/coding-conventions.html) and [.editorconfig](.editorconfig)
- Use explicit imports rather than fully qualified names in code
- Avoid `lateinit`; prefer constructor parameters or `lazy`
- Justify every `!!`, `@OptIn`, and `@Suppress` with a brief comment at the narrowest scope
- Use multi-line KDoc ending with a period for public APIs and rules; use lowercase non-doc line comments describing current state only
- Test classes must use the `Spec.kt` suffix and JUnit 5

## Commit & Contribution Policy

- Follow [Conventional Commits](https://www.conventionalcommits.org/) with subject lines <= 72 characters
- Credit AI agents with a `Co-authored-by:` trailer in commit messages
- **Always target `https://github.com/lunaynx/defekt` for PRs and never upstream `detekt/detekt`**
- All automated checks (`./gradlew check`) must pass before commit/PR

## License

This project is licensed under the [Apache License 2.0](LICENSE).
