package com.cineflow.app.ui.components.catalogue

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HeroSectionSizingTest {

    @Test
    fun `hero uses 16 by 9 height when below max`() {
        val height = calculateHeroHeight(availableWidth = 360.dp, maxHeight = 420.dp)
        assertEquals(202.5.dp, height)
    }

    @Test
    fun `hero caps height on wide layouts`() {
        val height = calculateHeroHeight(availableWidth = 900.dp, maxHeight = 420.dp)
        assertEquals(420.dp, height)
    }

    @Test
    fun `hero height uses default max at boundary`() {
        val height = calculateHeroHeight(availableWidth = 800.dp)
        assertEquals(420.dp, height)
    }
}
