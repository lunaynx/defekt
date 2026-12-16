package dev.defekt.test

import dev.defekt.api.Finding
import dev.defekt.api.Location

/**
 * Shorthand accessor for [Finding.entity]'s [Location].
 */
val Finding.location: Location
    get() = entity.location
