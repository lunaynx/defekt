package dev.defekt.api

import dev.drewhamilton.poko.Poko
import java.nio.file.Path

/**
 * Specifies a position within a Kotlin source file.
 */
@Poko
class Location(
    val source: SourceLocation,
    val endSource: SourceLocation,
    val text: TextLocation,
    val path: Path,
) : Comparable<Location> {

    override fun compareTo(other: Location): Int = compareValuesBy(this, other, { it.path }, { it.source })
}

/**
 * Stores 1-based line and column coordinates within a source file.
 */
@Poko
class SourceLocation(val line: Int, val column: Int) : Comparable<SourceLocation> {
    init {
        require(line > 0) { "The source location line must be greater than 0" }
        require(column > 0) { "The source location column must be greater than 0" }
    }

    override fun toString(): String = "$line:$column"

    override fun compareTo(other: SourceLocation): Int = compareValuesBy(this, other, { it.line }, { it.column })
}

/**
 * Stores 0-based inclusive start and exclusive end character offsets within a source file.
 */
@Poko
class TextLocation(val start: Int, val end: Int) {
    init {
        require(start >= 0) { "start can't be negative" }
        require(end >= start) { "end must be greater than or equal to start" }
    }

    override fun toString(): String = "$start:$end"
}
