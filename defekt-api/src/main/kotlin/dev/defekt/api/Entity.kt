package dev.defekt.api

import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirDeclaration

/**
 * Identifies a source code fragment targeted by a [Finding].
 */
class Entity(
    val signature: String,
    val location: Location,
    val source: KtSourceElement? = null,
    val element: FirElement? = null,
) {

    override fun toString(): String = "Entity(signature=$signature, location=$location)"

    companion object {

        /**
         * Creates an [Entity] for [element] within [context].
         */
        fun from(element: FirElement, context: DefektFileContext): Entity {
            val source = element.source
            val location = source?.let(context::locationOf) ?: context.locationOf(0, 0)
            return Entity(
                signature = context.signatureOf(element),
                location = location,
                source = source,
                element = element,
            )
        }

        /**
         * Creates an [Entity] positioned at the identifier of [declaration] within [context].
         */
        fun atName(declaration: FirDeclaration, context: DefektFileContext): Entity {
            val nameSource = context.nameSourceOf(declaration) ?: declaration.source
            val location = nameSource?.let(context::locationOf) ?: context.locationOf(0, 0)
            return Entity(
                signature = context.signatureOf(declaration),
                location = location,
                source = nameSource,
                element = declaration,
            )
        }

        /**
         * Creates an [Entity] for a [KtSourceElement] within [context].
         */
        fun from(source: KtSourceElement, context: DefektFileContext): Entity =
            Entity(
                signature = context.signatureOf(source),
                location = context.locationOf(source),
                source = source,
                element = null,
            )

        /**
         * Creates an [Entity] for a LightTree [node] within [context].
         */
        fun from(node: LighterASTNode, context: DefektFileContext): Entity =
            Entity(
                signature = context.signatureOf(node),
                location = context.locationOf(node),
                source = context.sourceElementOf(node),
                element = null,
            )
    }
}
