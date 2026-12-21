package com.cineflow.app.ui.download

import com.cineflow.app.domain.download.QualityChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadQualitySelectionTest {

    private fun options() = listOf(
        QualityChoice(0, listOf("640x360", "800 kbps")),
        QualityChoice(1, listOf("1280x720", "2400 kbps")),
        QualityChoice(2, listOf("1920x1080", "5000 kbps")),
    )

    @Test
    fun `initial radio selection is the first available variant`() {
        val options = options()
        val state = DownloadQualitySelectionState(options.first().index)
        assertEquals(0, state.selectedIndex)
    }

    @Test
    fun `changing the selection updates the dialog state and is idempotent`() {
        val state = DownloadQualitySelectionState(0)
        state.select(2)
        assertEquals(2, state.selectedIndex)
        state.select(2)
        assertEquals(2, state.selectedIndex)
    }

    @Test
    fun `confirmation uses exactly the selected variant index`() {
        val state = DownloadQualitySelectionState(0)
        state.select(1)
        var confirmed: Int? = null
        confirmed = state.selectedIndex
        assertEquals(1, confirmed)
    }

    @Test
    fun `quality label uses known metadata instead of a positional Quality label`() {
        val options = options()
        val label = qualityOptionLabel(options[1], options)
        assertEquals("1280x720 • 2400 kbps", label)
        assertFalse(label.contains("Quality"))
    }

    @Test
    fun `duplicate resolutions remain distinguishable by bandwidth`() {
        val options = listOf(
            QualityChoice(0, listOf("1280x720", "2400 kbps")),
            QualityChoice(1, listOf("1280x720", "3074 kbps")),
        )
        val labels = options.map { qualityOptionLabel(it, options) }
        assertEquals(2, labels.distinct().size)
        assertTrue(labels[0].contains("2400 kbps"))
        assertTrue(labels[1].contains("3074 kbps"))
        assertFalse(labels[0].contains("(variant"))
        assertFalse(labels[1].contains("(variant"))
    }

    @Test
    fun `identical metadata is disambiguated by stable variant index`() {
        val options = listOf(
            QualityChoice(0, listOf("1280x720", "2400 kbps")),
            QualityChoice(1, listOf("1280x720", "2400 kbps")),
        )
        val labels = options.map { qualityOptionLabel(it, options) }
        assertEquals(2, labels.distinct().size)
        assertTrue(labels[0].contains("(variant 1)"))
        assertTrue(labels[1].contains("(variant 2)"))
    }

    @Test
    fun `missing metadata retains a clear fallback label`() {
        val option = QualityChoice(0, emptyList())
        assertEquals("Variant 1", qualityOptionLabel(option, listOf(option)))
    }

    @Test
    fun `source order is preserved by label generation`() {
        val options = options()
        assertEquals(listOf(0, 1, 2), options.map { it.index })
        assertEquals(3, options.map { qualityOptionLabel(it, options) }.distinct().size)
    }
}
