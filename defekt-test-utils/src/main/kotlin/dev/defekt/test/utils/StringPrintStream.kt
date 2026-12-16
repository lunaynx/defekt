package dev.defekt.test.utils

import java.io.ByteArrayOutputStream
import java.io.PrintStream

/**
 * In-memory [PrintStream] that captures written output into a [String].
 */
class StringPrintStream private constructor(
    private val stream: ByteArrayOutputStream,
) : PrintStream(stream) {

    /**
     * Creates a new empty [StringPrintStream].
     */
    constructor() : this(ByteArrayOutputStream())

    override fun toString(): String = stream.toString()
}
