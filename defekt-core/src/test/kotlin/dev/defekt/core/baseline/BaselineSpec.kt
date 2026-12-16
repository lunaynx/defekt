package dev.defekt.core.baseline

import dev.defekt.api.Severity
import dev.defekt.core.findings.RecordedFinding
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class BaselineSpec {

    @Test
    fun `round trips baseline xml preserving manual and current issues`(@TempDir tempDir: Path) {
        val baselineFile = tempDir.resolve("baseline.xml")
        val format = BaselineFormat()
        val original = format.of(
            manuallySuppressedIssues = linkedSetOf("RuleA:Foo.kt:Foo#bar"),
            currentIssues = linkedSetOf("RuleB:Baz.kt:Baz#qux"),
        )

        format.write(baselineFile, original)
        val loaded = DefaultBaseline.load(baselineFile)

        assertThat(loaded).isEqualTo(original)
        assertThat(loaded.contains("RuleA:Foo.kt:Foo#bar")).isTrue()
        assertThat(loaded.contains("RuleB:Baz.kt:Baz#qux")).isTrue()
        assertThat(loaded.contains("RuleC:Other.kt:Other")).isFalse()
    }

    @Test
    fun `updater merges new findings into current issues while preserving manual suppressions`(@TempDir tempDir: Path) {
        val baselineFile = tempDir.resolve("baseline.xml")
        val format = BaselineFormat()
        format.write(
            baselineFile,
            format.of(
                manuallySuppressedIssues = linkedSetOf("ManualRule:A.kt:A"),
                currentIssues = linkedSetOf("OldRule:Old.kt:Old"),
            ),
        )

        val findings = listOf(
            sampleFinding("ManualRule:A.kt:A", "ManualRule", "A.kt", "A"),
            sampleFinding("NewRule:B.kt:B", "NewRule", "B.kt", "B"),
            sampleFinding("AnotherRule:A.kt:A", "AnotherRule", "A.kt", "A"),
        )

        val updated = BaselineUpdater(format).update(baselineFile, findings)

        assertThat(updated.manuallySuppressedIssues).containsExactly("ManualRule:A.kt:A")
        assertThat(updated.currentIssues).containsExactly("AnotherRule:A.kt:A", "NewRule:B.kt:B")
        assertThat(DefaultBaseline.load(baselineFile)).isEqualTo(updated)
    }

    @Test
    fun `throws InvalidState on malformed baseline xml`(@TempDir tempDir: Path) {
        val malformed = tempDir.resolve("bad.xml")
        malformed.writeText("<SmellBaseline><CurrentIssues></SmellBaseline>")

        assertThatThrownBy { BaselineFormat().read(malformed) }
            .isInstanceOf(BaselineFormat.InvalidState::class.java)
    }

    private fun sampleFinding(baselineId: String, ruleId: String, fileName: String, signature: String): RecordedFinding =
        RecordedFinding(
            baselineId = baselineId,
            ruleId = ruleId,
            ruleSetId = "style",
            filePath = "src/$fileName",
            fileName = fileName,
            signature = signature,
            message = "Violation",
            line = 1,
            column = 1,
            endLine = 1,
            endColumn = 5,
            startOffset = 0,
            endOffset = 4,
            severity = Severity.Warning,
            baselined = false,
        )
}
