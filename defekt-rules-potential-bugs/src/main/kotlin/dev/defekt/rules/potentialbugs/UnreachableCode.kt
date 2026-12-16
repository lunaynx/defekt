package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirControlFlowGraphOwner
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.resolve.dfa.cfg.CFGNode
import org.jetbrains.kotlin.fir.resolve.dfa.cfg.ControlFlowGraph
import org.jetbrains.kotlin.fir.resolve.dfa.cfg.EnterNodeMarker
import org.jetbrains.kotlin.fir.resolve.dfa.cfg.ExitNodeMarker
import org.jetbrains.kotlin.fir.resolve.dfa.controlFlowGraph
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.canBeNull
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.resolvedType
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports unreachable code.
 * Code can be unreachable because it is behind return, throw, continue or break expressions.
 * This unreachable code should be removed as it serves no purpose.
 *
 * <noncompliant>
 * for (i in 1..2) {
 *     break
 *     println() // unreachable
 * }
 *
 * throw IllegalArgumentException()
 * println() // unreachable
 *
 * fun f() {
 *     return
 *     println() // unreachable
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.0.0")
class UnreachableCode(config: Config) :
    Rule(
        config,
        "Unreachable code detected. This code should be removed.",
    ) {

    private val visitedGraphs: MutableSet<ControlFlowGraph> = Collections.newSetFromMap(IdentityHashMap())
    private val deadSources: MutableList<KtSourceElement> = mutableListOf()
    private val uselessElvisSources: MutableList<KtSourceElement> = mutableListOf()

    override fun preVisit(root: FirFile) {
        visitedGraphs.clear()
        deadSources.clear()
        uselessElvisSources.clear()
    }

    override fun visitElement(element: FirElement) {
        if (element is FirControlFlowGraphOwner) {
            element.controlFlowGraphReference?.controlFlowGraph?.let(::collectDeadNodes)
        }
        super.visitElement(element)
    }

    override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
        val lhsType = elvisExpression.lhs.resolvedType
        if (lhsType !is ConeErrorType && !lhsType.hasError() && !lhsType.canBeNull(session)) {
            val source = elvisExpression.source
            if (source != null && source.kind == KtRealSourceElementKind) {
                val _ = uselessElvisSources.add(source)
            }
        }
        super.visitElvisExpression(elvisExpression)
    }

    override fun postVisit(root: FirFile) {
        val allCandidates = (uselessElvisSources + deadSources)
            .distinctBy { it.startOffset to it.endOffset }
            .sortedWith(compareBy<KtSourceElement> { it.startOffset }.thenByDescending { it.endOffset })

        val reported = mutableListOf<KtSourceElement>()
        for (source in allCandidates) {
            val isContainedInReported = reported.any { existing ->
                source.startOffset >= existing.startOffset && source.endOffset <= existing.endOffset
            }
            if (!isContainedInReported) {
                val _ = reported.add(source)
                report(
                    Finding(
                        Entity.from(source, fileContext),
                        "This expression is unreachable code which should either be used or removed.",
                    )
                )
            }
        }
    }

    private fun collectDeadNodes(graph: ControlFlowGraph) {
        if (!visitedGraphs.add(graph)) return

        val liveElements = Collections.newSetFromMap(IdentityHashMap<FirElement, Boolean>())
        val liveSpans = mutableListOf<Pair<Int, Int>>()
        for (node in graph.nodes) {
            if (!node.isDead) {
                val _ = liveElements.add(node.fir)
                val source = node.fir.source
                if (source != null && source.kind == KtRealSourceElementKind) {
                    val _ = liveSpans.add(source.startOffset to source.endOffset)
                }
            }
        }

        for (node in graph.nodes) {
            if (node.isDead && node.isReportableDeadNode() && node.fir !in liveElements) {
                val source = node.fir.source
                if (source != null && source.kind == KtRealSourceElementKind) {
                    // skip nodes whose span covers a live node in the same CFG (e.g. inline calls whose lambda always returns)
                    val coversLiveNode = liveSpans.any { (liveStart, liveEnd) ->
                        liveStart >= source.startOffset && liveEnd <= source.endOffset
                    }
                    if (!coversLiveNode) {
                        val _ = deadSources.add(source)
                    }
                }
            }
        }
        for (subGraph in graph.subGraphs) {
            collectDeadNodes(subGraph)
        }
    }

    private fun CFGNode<*>.isReportableDeadNode(): Boolean {
        if (this is EnterNodeMarker || this is ExitNodeMarker) return false
        val element = fir
        if (element !is FirStatement || element is FirBlock) return false
        return true
    }
}
