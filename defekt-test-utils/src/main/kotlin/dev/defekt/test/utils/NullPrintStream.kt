package dev.defekt.test.utils

import java.io.OutputStream
import java.io.PrintStream

/**
 * [PrintStream] that discards all written bytes.
 */
class NullPrintStream : PrintStream(NullOutputStream())

internal class NullOutputStream : OutputStream() {
    override fun write(b: Int) {
        // discard output
    }
}
