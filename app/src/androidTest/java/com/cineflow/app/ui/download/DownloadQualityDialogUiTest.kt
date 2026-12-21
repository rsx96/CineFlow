package com.cineflow.app.ui.download

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.download.QualityChoice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadQualityDialogUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val options = listOf(
        QualityChoice(0, listOf("640x360", "800 kbps")),
        QualityChoice(1, listOf("1280x720", "2400 kbps")),
    )

    private fun render(onConfirm: (Int) -> Unit) {
        composeRule.setContent {
            DownloadDialog(
                presentation = DownloadUiPresentation.QualityOptions(options),
                onSelectQuality = onConfirm,
                onConfirmDirectMedia = {},
                onCancel = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun initialSelectionIsFirstVariantAndIsVisiblyMarked() {
        render({})
        composeRule.onAllNodes(isSelectable())[0].assertIsSelected()
        composeRule.onAllNodes(isSelectable())[1].assertIsNotSelected()
        composeRule.onNodeWithText("640x360 • 800 kbps (initial selection)").assertExists()
    }

    @Test
    fun userSelectionMovesTheRadioAndConfirmUsesThatVariant() {
        val confirmed = mutableListOf<Int>()
        render { confirmed += it }
        composeRule.onNodeWithText("1280x720 • 2400 kbps").performClick()
        composeRule.onAllNodes(isSelectable())[1].assertIsSelected()
        composeRule.onAllNodes(isSelectable())[0].assertIsNotSelected()
        composeRule.onNodeWithText("Download").performClick()
        assertEquals(listOf(1), confirmed)
    }

    @Test
    fun recompositionDoesNotResetTheUserSelection() {
        composeRule.setContent {
            RecomposingHost(options)
        }
        composeRule.onNodeWithText("1280x720 • 2400 kbps").performClick()
        composeRule.onNodeWithText("Recompose").performClick()
        composeRule.onAllNodes(isSelectable())[1].assertIsSelected()
        composeRule.onAllNodes(isSelectable())[0].assertIsNotSelected()
    }

    @Composable
    private fun RecomposingHost(options: List<QualityChoice>) {
        var tick by remember { mutableIntStateOf(0) }
        Button(onClick = { tick++ }) { Text("Recompose") }
        DownloadDialog(
            presentation = DownloadUiPresentation.QualityOptions(options),
            onSelectQuality = {},
            onConfirmDirectMedia = {},
            onCancel = {},
            onDismiss = {},
        )
    }
}
