package dev.defekt.generator.collection.exception

/**
 * Thrown when a rule's `<noncompliant>` or `<compliant>` KDoc code example block is malformed.
 */
class InvalidCodeExampleDocumentationException(ruleName: String) :
    RuntimeException("Invalid rule documentation for noncompliant and compliant code examples in $ruleName.")
