package com.cineflow.app.ui.debug

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.cineflow.app.debug.experiment.DebugWvcExperimentActivity

@Composable
fun DebugHarnessTopBarAction() {
    val context = LocalContext.current
    TextButton(onClick = {
        context.startActivity(Intent(context, DebugWvcExperimentActivity::class.java))
    }) {
        Text("DBG")
    }
}
