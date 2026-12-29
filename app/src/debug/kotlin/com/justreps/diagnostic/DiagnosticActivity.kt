package com.justreps.diagnostic

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.justreps.JustRepsApplication
import com.justreps.dev.DiagStore
import com.justreps.ui.theme.JustRepsTheme

/**
 * Developer diagnostics (debug builds only):
 * live sensor signals with thresholds, detector state and event log, CSV recording, replay of stored
 * recordings against ground truth, and live parameter tuning (saved to params.json, which the normal
 * workout also uses in debug builds).
 */
class DiagnosticActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as JustRepsApplication
        setContent { JustRepsTheme { DiagRoot(app) } }
    }
}

@Composable
private fun DiagRoot(app: JustRepsApplication) {
    val nav = rememberSwipeDismissableNavController()
    val store = remember { DiagStore(app) }
    AppScaffold {
        SwipeDismissableNavHost(navController = nav, startDestination = "menu") {
            composable("menu") {
                DiagMenu(store, onLive = { nav.navigate("live") }, onRecordings = { nav.navigate("recordings") }, onParams = { nav.navigate("params") })
            }
            composable("live") { LiveScreen(app, store) }
            composable("recordings") { RecordingsScreen(store) { nav.navigate("recording/$it") } }
            composable("recording/{name}") { entry ->
                RecordingDetailScreen(store, entry.arguments?.getString("name") ?: "")
            }
            composable("params") { ParamsScreen(store) }
        }
    }
}
