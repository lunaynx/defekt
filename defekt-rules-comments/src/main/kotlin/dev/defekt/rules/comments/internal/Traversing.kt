package dev.defekt.rules.comments.internal

import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isProtected
import dev.defekt.fir.utils.isPublic
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration

internal fun Collection<FirClass>.isPublicInherited(considerProtectedAsPublic: Boolean = false): Boolean =
    all { enclosing ->
        enclosing.isPublic || (considerProtectedAsPublic && enclosing.isProtected)
    }

internal fun FirMemberDeclaration.isPublicNotOverridden(considerProtectedAsPublic: Boolean = false): Boolean =
    !isOverride && (isPublic || (considerProtectedAsPublic && isProtected))
