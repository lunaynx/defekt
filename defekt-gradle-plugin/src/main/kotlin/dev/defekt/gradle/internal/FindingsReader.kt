package dev.defekt.gradle.internal

import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText

internal data class RecordedFinding(
    val baselineId: String,
    val ruleId: String,
    val ruleSetId: String,
    val filePath: String,
    val fileName: String,
    val signature: String,
    val message: String,
    val line: Int,
    val column: Int,
    val endLine: Int,
    val endColumn: Int,
    val startOffset: Int,
    val endOffset: Int,
    val severity: String,
    val baselined: Boolean,
)

internal object FindingsReader {

    private const val FILE_EXTENSION = ".json"

    fun readAll(findingsDirs: Iterable<Path>): List<RecordedFinding> =
        findingsDirs
            .flatMap(::readDir)
            .sortedWith(
                compareBy<RecordedFinding>(
                    { it.filePath },
                    { it.line },
                    { it.column },
                    { it.ruleId },
                    { it.signature },
                )
            )

    private fun readDir(findingsDir: Path): List<RecordedFinding> {
        if (!findingsDir.exists() || !findingsDir.isDirectory()) {
            return emptyList()
        }
        return findingsDir.listDirectoryEntries("*$FILE_EXTENSION")
            .filter { it.isRegularFile() }
            .sortedBy { it.fileName.toString() }
            .flatMap { file -> decodeFindings(file.readText(StandardCharsets.UTF_8)) }
    }

    internal fun decodeFindings(json: String): List<RecordedFinding> {
        val parser = FindingsJsonParser(json)
        val result = parser.parseArray()
        parser.expectEnd()
        return result
    }
}

private class FindingsJsonParser(private val input: String) {
    private var pos: Int = 0

    fun parseArray(): List<RecordedFinding> {
        skipWhitespace()
        expect('[')
        skipWhitespace()
        val items = mutableListOf<RecordedFinding>()
        if (peek() == ']') {
            pos++
            return items
        }
        while (true) {
            skipWhitespace()
            val _ = items.add(parseFindingObject())
            skipWhitespace()
            when (val next = peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return items
                }
                else -> fail("Expected ',' or ']' in JSON array, found '$next'")
            }
        }
    }

    fun expectEnd() {
        skipWhitespace()
        if (pos != input.length) {
            fail("Unexpected trailing content at index $pos")
        }
    }

    private fun parseFindingObject(): RecordedFinding {
        expect('{')
        skipWhitespace()
        val fields = mutableMapOf<String, Any>()
        if (peek() != '}') {
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                fields[key] = parsePrimitive()
                skipWhitespace()
                when (val next = peek()) {
                    ',' -> pos++
                    '}' -> break
                    else -> fail("Expected ',' or '}' in JSON object, found '$next'")
                }
            }
        }
        expect('}')
        return RecordedFinding(
            baselineId = fields.requireString("baselineId"),
            ruleId = fields.requireString("ruleId"),
            ruleSetId = fields.requireString("ruleSetId"),
            filePath = fields.requireString("filePath"),
            fileName = fields.requireString("fileName"),
            signature = fields.requireString("signature"),
            message = fields.requireString("message"),
            line = fields.requireInt("line"),
            column = fields.requireInt("column"),
            endLine = fields.requireInt("endLine"),
            endColumn = fields.requireInt("endColumn"),
            startOffset = fields.requireInt("startOffset"),
            endOffset = fields.requireInt("endOffset"),
            severity = fields.requireString("severity"),
            baselined = fields.requireBoolean("baselined"),
        )
    }

    private fun parsePrimitive(): Any =
        when (val ch = peek()) {
            '"' -> parseString()
            't' -> {
                expectLiteral("true")
                true
            }
            'f' -> {
                expectLiteral("false")
                false
            }
            '-', in '0'..'9' -> parseInt()
            else -> fail("Unexpected JSON value starting with '$ch'")
        }

    private fun parseString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= input.length) fail("Unterminated escape sequence")
                    when (val escaped = input[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) fail("Incomplete unicode escape")
                            val hex = input.substring(pos, pos + 4)
                            pos += 4
                            out.append(hex.toInt(16).toChar())
                        }
                        else -> fail("Invalid escape character '\\$escaped'")
                    }
                }
                else -> out.append(ch)
            }
        }
        fail("Unterminated JSON string")
    }

    private fun parseInt(): Int {
        val start = pos
        if (peek() == '-') pos++
        while (pos < input.length && input[pos] in '0'..'9') {
            pos++
        }
        return input.substring(start, pos).toIntOrNull()
            ?: fail("Invalid integer at index $start")
    }

    private fun expectLiteral(literal: String) {
        if (!input.regionMatches(pos, literal, 0, literal.length)) {
            fail("Expected '$literal' at index $pos")
        }
        pos += literal.length
    }

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            fail("Expected '$expected' at index $pos")
        }
        pos++
    }

    private fun peek(): Char =
        if (pos < input.length) input[pos] else fail("Unexpected end of JSON input")

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos++
        }
    }

    private fun Map<String, Any>.requireString(key: String): String =
        this[key] as? String ?: fail("Missing or non-string field '$key'")

    private fun Map<String, Any>.requireInt(key: String): Int =
        this[key] as? Int ?: fail("Missing or non-int field '$key'")

    private fun Map<String, Any>.requireBoolean(key: String): Boolean =
        this[key] as? Boolean ?: fail("Missing or non-boolean field '$key'")

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)
}
