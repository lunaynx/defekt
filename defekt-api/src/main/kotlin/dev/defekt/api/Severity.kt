package dev.defekt.api

/**
 * Severity level for reported findings and issues.
 *
 * Defekt defaults to [Warning] (Error Prone style) and allows promoting rules to [Error]
 * via configuration or Kotlin's `-Xwarning-level` flag.
 */
enum class Severity {
    Error,
    Warning,
    Info,
}
