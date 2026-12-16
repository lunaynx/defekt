package dev.defekt.api

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import kotlin.io.path.Path

class LocationSpec {

    @Test
    fun `validates source and text locations`() {
        val location = Location(
            source = SourceLocation(1, 5),
            endSource = SourceLocation(2, 10),
            text = TextLocation(4, 20),
            path = Path("Foo.kt"),
        )

        assertThat(location.source.toString()).isEqualTo("1:5")
        assertThat(location.text.toString()).isEqualTo("4:20")
    }

    @Test
    fun `rejects invalid source and text coordinates`() {
        assertThatIllegalArgumentException().isThrownBy { SourceLocation(0, 1) }
        assertThatIllegalArgumentException().isThrownBy { SourceLocation(1, 0) }
        assertThatIllegalArgumentException().isThrownBy { TextLocation(-1, 0) }
        assertThatIllegalArgumentException().isThrownBy { TextLocation(5, 4) }
    }

    @Test
    fun `compares locations by path then source`() {
        val a = Location(SourceLocation(1, 2), SourceLocation(1, 3), TextLocation(1, 2), Path("A.kt"))
        val b = Location(SourceLocation(2, 1), SourceLocation(2, 2), TextLocation(5, 6), Path("A.kt"))
        val c = Location(SourceLocation(1, 1), SourceLocation(1, 2), TextLocation(0, 1), Path("B.kt"))

        assertThat(listOf(c, b, a).sorted()).containsExactly(a, b, c)
    }
}
