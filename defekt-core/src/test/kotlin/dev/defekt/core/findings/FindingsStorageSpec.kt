package dev.defekt.core.findings

import dev.defekt.api.Severity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.exists

class FindingsStorageSpec {

    @Test
    fun `round trips findings with escaped characters and sorts deterministically`(@TempDir tempDir: Path) {
        val findingsDir = tempDir.resolve("findings")
        val findingA = RecordedFinding(
            baselineId = "MagicNumber:Alpha.kt:Alpha#run",
            ruleId = "MagicNumber",
            ruleSetId = "style",
            filePath = "src/main/kotlin/Alpha.kt",
            fileName = "Alpha.kt",
            signature = "Alpha#run",
            message = "Avoid \"42\"\\nwith\ttabs and \\ backslashes",
            line = 12,
            column = 9,
            endLine = 12,
            endColumn = 11,
            startOffset = 120,
            endOffset = 122,
            severity = Severity.Error,
            baselined = false,
        )
        val findingB = findingA.copy(
            baselineId = "UnusedImport:Beta.kt:Beta",
            ruleId = "UnusedImport",
            filePath = "src/main/kotlin/Beta.kt",
            fileName = "Beta.kt",
            signature = "Beta",
            line = 3,
            column = 1,
            severity = Severity.Warning,
            baselined = true,
        )

        FindingsStorage.writeForFile(findingsDir, findingB.filePath, listOf(findingB))
        FindingsStorage.writeForFile(findingsDir, findingA.filePath, listOf(findingA))

        val loaded = FindingsStorage.readAll(findingsDir)
        assertThat(loaded).containsExactly(findingA, findingB)
    }

    @Test
    fun `overwrites previous file entry and deletes entry when findings become empty`(@TempDir tempDir: Path) {
        val findingsDir = tempDir.resolve("findings")
        val filePath = "src/main/kotlin/Sample.kt"
        val initial = RecordedFinding(
            baselineId = "RuleOne:Sample.kt:Sample",
            ruleId = "RuleOne",
            ruleSetId = "style",
            filePath = filePath,
            fileName = "Sample.kt",
            signature = "Sample",
            message = "Initial",
            line = 1,
            column = 1,
            endLine = 1,
            endColumn = 5,
            startOffset = 0,
            endOffset = 4,
            severity = Severity.Warning,
            baselined = false,
        )
        val updated = initial.copy(message = "Updated", line = 4)

        FindingsStorage.writeForFile(findingsDir, filePath, listOf(initial))
        val entry = FindingsStorage.entryPath(findingsDir, filePath)
        assertThat(entry.exists()).isTrue()

        FindingsStorage.writeForFile(findingsDir, filePath, listOf(updated))
        assertThat(FindingsStorage.readAll(findingsDir)).containsExactly(updated)

        FindingsStorage.writeForFile(findingsDir, filePath, emptyList())
        assertThat(entry.exists()).isFalse()
        assertThat(FindingsStorage.readAll(findingsDir)).isEmpty()
    }
}
