package com.cineflow.app.debug.experiment

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.cineflow.app.BuildConfig
import com.cineflow.app.ui.theme.CineFlowTheme

/**
 * Debug-only isolated experiment harness. Not registered in main manifest, no launcher, no deep link.
 * Do not use for production casting integration.
 */
class DebugWvcExperimentActivity : ComponentActivity() {

    private val viewModel: DebugWvcExperimentViewModel by viewModels {
        DebugWvcExperimentViewModel.factory(application)
    }

    private val localDownloadViewModel: DebugLocalDownloadHandoffViewModel by viewModels {
        DebugLocalDownloadHandoffViewModel.factory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            CineFlowTheme {
                DebugWvcExperimentScreen(
                    viewModel = viewModel,
                    localDownloadViewModel = localDownloadViewModel,
                    onBack = { finish() },
                )
            }
        }
    }
}
