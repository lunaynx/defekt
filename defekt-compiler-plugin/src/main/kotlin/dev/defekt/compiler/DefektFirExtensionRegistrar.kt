package dev.defekt.compiler

import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar

/**
 * Registers defekt's dynamic [DefektDiagnostics] container and [DefektAdditionalCheckersExtension]
 * with a Kotlin K2 FIR session.
 */
class DefektFirExtensionRegistrar(
    private val runtime: DefektRuntime,
) : FirExtensionRegistrar() {

    override fun ExtensionRegistrarContext.configurePlugin() {
        registerDiagnosticContainers(runtime.diagnostics)
        +FirAdditionalCheckersExtension.Factory { session ->
            DefektAdditionalCheckersExtension(session, runtime)
        }
    }
}
