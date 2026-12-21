package com.cineflow.app.ui.components.catalogue

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class PosterCardSizingTest {

    @Test
    fun `null card width defers sizing to caller modifier`() {
        assertSame(Modifier, resolvePosterCardWidthModifier(null))
    }

    @Test
    fun `explicit card width applies fixed width modifier`() {
        val modifier = resolvePosterCardWidthModifier(140.dp)
        assertNotSame(Modifier, modifier)
    }
}
