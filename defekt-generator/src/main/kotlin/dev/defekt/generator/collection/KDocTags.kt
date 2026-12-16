package dev.defekt.generator.collection

import org.jetbrains.kotlin.kdoc.psi.impl.KDocSection
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Returns the default [KDocSection] of this class or object, if present.
 */
fun KtClassOrObject.kDocSection(): KDocSection? = docComment?.getDefaultSection()

/**
 * Returns `true` if this class or object declares a KDoc tag named [tagName].
 */
fun KtClassOrObject.hasKDocTag(tagName: String): Boolean = kDocSection()?.findTagByName(tagName) != null

/**
 * Returns `true` if this class or object uses the unsupported `@configuration` KDoc tag.
 */
fun KtClassOrObject.hasConfigurationKDocTag(): Boolean = hasKDocTag(TAG_CONFIGURATION)

private const val TAG_CONFIGURATION = "configuration"
