package dev.defekt.core.findings

import dev.defekt.api.Severity
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Stores and reads per-source-file [RecordedFinding] JSON files inside a compilation findings directory.
 *
 * Each source file maps deterministically via SHA-256 of its normalized path to a single JSON file so
 * incremental compilation cleanly overwrites or deletes findings per recompiled file.
 */
object FindingsStorage {

    private const val FILE_EXTENSION = ".json"

    /**
     * Atomically writes [findings] for [sourceFilePath] into [findingsDir], or deletes the entry if empty.
     */
    fun writeForFile(findingsDir: Path, sourceFilePath: String, findings: List<RecordedFinding>) {
        val target = entryPath(findingsDir, sourceFilePath)
        if (findings.isEmpty()) {
            val _ = target.deleteIfExists()
            return
        }
        findingsDir.createDirectories()
        val tempFile = Files.createTempFile(findingsDir, "defekt-", ".tmp")
        try {
            tempFile.writeText(encodeFindings(findings), StandardCharsets.UTF_8)
            try {
                val _ = Files.move(
                    tempFile,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                val _ = Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            val _ = tempFile.deleteIfExists()
            throw error
        }
    }

    /**
     * Deletes the stored findings file for [sourceFilePath] inside [findingsDir] if present.
     */
    fun deleteForFile(findingsDir: Path, sourceFilePath: String) {
        val _ = entryPath(findingsDir, sourceFilePath).deleteIfExists()
    }

    /**
     * Reads and aggregates all [RecordedFinding]s stored in [findingsDir], sorted deterministically.
     */
    fun readAll(findingsDir: Path): List<RecordedFinding> {
        if (!findingsDir.exists() || !findingsDir.isDirectory()) {
            return emptyList()
        }
        return findingsDir.listDirectoryEntries("*$FILE_EXTENSION")
            .filter { it.isRegularFile() }
            .sortedBy { it.fileName.toString() }
            .flatMap { file -> decodeFindings(file.readText(StandardCharsets.UTF_8)) }
            .sortedWith(
                compareBy<RecordedFinding>(
                    { it.filePath },
                    { it.line },
                    { it.column },
                    { it.ruleId },
                    { it.signature },
                )
            )
    }

    /**
     * Reads and aggregates all [RecordedFinding]s across multiple [findingsDirs].
     */
    fun readAll(findingsDirs: Iterable<Path>): List<RecordedFinding> =
        findingsDirs
            .flatMap { readAll(it) }
            .sortedWith(
                compareBy<RecordedFinding>(
                    { it.filePath },
                    { it.line },
                    { it.column },
                    { it.ruleId },
                    { it.signature },
                )
            )

    /**
     * Returns the deterministic per-file JSON path inside [findingsDir] for [sourceFilePath].
     */
    fun entryPath(findingsDir: Path, sourceFilePath: String): Path {
        val normalized = sourceFilePath.replace('\\', '/')
        val hash = sha256Hex(normalized)
        return findingsDir.resolve("$hash$FILE_EXTENSION")
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }

    internal fun encodeFindings(findings: List<RecordedFinding>): String =
        buildString {
            append('[')
            findings.forEachIndexed { index, finding ->
                if (index > 0) append(',')
                append('\n')
                append("  {")
                appendField("baselineId", finding.baselineId, first = true)
                appendField("ruleId", finding.ruleId)
                appendField("ruleSetId", finding.ruleSetId)
                appendField("filePath", finding.filePath)
                appendField("fileName", finding.fileName)
                appendField("signature", finding.signature)
                appendField("message", finding.message)
                appendIntField("line", finding.line)
                appendIntField("column", finding.column)
                appendIntField("endLine", finding.endLine)
                appendIntField("endColumn", finding.endColumn)
                appendIntField("startOffset", finding.startOffset)
                appendIntField("endOffset", finding.endOffset)
                appendField("severity", finding.severity.name)
                appendBooleanField("baselined", finding.baselined)
                append('}')
            }
            if (findings.isNotEmpty()) append('\n')
            append("]\n")
        }

    internal fun decodeFindings(json: String): List<RecordedFinding> {
        val parser = JsonParser(json)
        val result = parser.parseArray()
        parser.expectEnd()
        return result
    }

    private fun StringBuilder.appendField(name: String, value: String, first: Boolean = false) {
        if (!first) append(',')
        appendJsonString(name)
        append(':')
        appendJsonString(value)
    }

    private fun StringBuilder.appendIntField(name: String, value: Int) {
        append(',')
        appendJsonString(name)
        append(':')
        append(value)
    }

    private fun StringBuilder.appendBooleanField(name: String, value: Boolean) {
        append(',')
        appendJsonString(name)
        append(':')
        append(value)
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

private class JsonParser(private val input: String) {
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
            items.add(parseFindingObject())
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
                val value = parsePrimitive()
                fields[key] = value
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
            severity = Severity.valueOf(fields.requireString("severity")),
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
