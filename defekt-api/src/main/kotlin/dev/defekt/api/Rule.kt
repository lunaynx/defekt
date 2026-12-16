package dev.defekt.api

import dev.defekt.api.internal.validateIdentifier
import dev.drewhamilton.poko.Poko
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import java.net.URI
import java.util.Locale

/**
 * Base class for all defekt static analysis rules operating directly on Kotlin 2.5 FIR and LightTree.
 *
 * Subclasses override [FirVisitorVoid] visit methods and call [report] when a violation is detected.
 *
 * @property config the configuration slice for this rule.
 * @property description a human-readable explanation of what this rule detects.
 * @property url an optional documentation URL for this rule.
 */
abstract class Rule(
    val config: Config,
    val description: String,
    val url: URI? = null,
) : FirVisitorVoid() {

    /**
     * Identifier for this rule, defaulting to the simple class name.
     */
    open val ruleName: RuleName
        get() = RuleName(javaClass.simpleName)

    /**
     * Multiplatform checker kind determining whether this rule runs in common or platform passes.
     */
    open val mppCheckerKind: MppCheckerKind
        get() = MppCheckerKind.Common

    private var activeFileContext: DefektFileContext? = null
    private val findings: MutableList<Finding> = mutableListOf()

    /**
     * The active [DefektFileContext] for the file currently being visited.
     */
    protected val fileContext: DefektFileContext
        get() = checkNotNull(activeFileContext) {
            "DefektFileContext is only available while visitFile() is executing."
        }

    /**
     * The active compiler [FirSession] for the current file.
     */
    protected val session: FirSession
        get() = fileContext.session

    /**
     * The [FirFile] currently being visited.
     */
    protected val currentFile: FirFile
        get() = fileContext.file

    /**
     * The active [LanguageVersionSettings] for the current compilation.
     */
    protected val languageVersionSettings: LanguageVersionSettings
        get() = fileContext.languageVersionSettings

    /**
     * The [LightTreeContext] for the current file, or `null` if the compiler ran without LightTree.
     */
    protected val lightTree: LightTreeContext?
        get() = fileContext.lightTree

    /**
     * Runs this rule over [context] and returns all reported [Finding]s.
     */
    fun visitFile(context: DefektFileContext): List<Finding> {
        findings.clear()
        activeFileContext = context
        try {
            preVisit(context.file)
            visit(context.file)
            postVisit(context.file)
            return findings.toList()
        } finally {
            activeFileContext = null
        }
    }

    /**
     * Hook invoked before [visit] starts traversing [root].
     */
    protected open fun preVisit(root: FirFile) {
        // nothing to do by default
    }

    /**
     * Entry point for traversing [root]; defaults to accepting this visitor.
     */
    open fun visit(root: FirFile) {
        root.accept(this)
    }

    /**
     * Hook invoked after [visit] finishes traversing [root].
     */
    protected open fun postVisit(root: FirFile) {
        // nothing to do by default
    }

    override fun visitElement(element: FirElement) {
        element.acceptChildren(this)
    }

    /**
     * Records a [Finding] produced by this rule.
     */
    protected fun report(finding: Finding) {
        findings.add(finding)
    }

    /**
     * Records a finding targeting [element] with [message].
     */
    protected fun report(element: FirElement, message: String) {
        report(Finding(Entity.from(element, fileContext), message))
    }

    /**
     * Records a finding targeting [source] with [message].
     */
    protected fun report(source: KtSourceElement, message: String) {
        report(Finding(Entity.from(source, fileContext), message))
    }

    /**
     * Records a finding targeting LightTree [node] with [message].
     */
    protected fun report(node: LighterASTNode, message: String) {
        report(Finding(Entity.from(node, fileContext), message))
    }
}

/**
 * Validated rule identifier with uppercase Kotlin compiler diagnostic name mapping.
 */
@Poko
class RuleName(val value: String) {
    init {
        validateIdentifier(value)
    }

    /**
     * Uppercase diagnostic factory name compatible with Kotlin's native `@Suppress` and `-Xwarning-level`.
     */
    val diagnosticName: String
        get() = value.uppercase(Locale.ROOT)

    override fun toString(): String = value
}
