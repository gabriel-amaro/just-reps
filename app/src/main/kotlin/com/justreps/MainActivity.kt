package com.justreps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.wear.ambient.AmbientLifecycleObserver
import com.justreps.ui.AppRoot
import com.justreps.ui.theme.JustRepsTheme

class MainActivity : ComponentActivity() {

    /** True while the watch shows this activity in ambient (always-on, low power) mode. */
    private val ambient = mutableStateOf(false)

    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) { ambient.value = true }
            override fun onExitAmbient() { ambient.value = false }
            override fun onUpdateAmbient() = Unit
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ambientObserver)
        setContent {
            JustRepsTheme {
                AppRoot(ambient = ambient.value, onLeave = { moveTaskToBack(true) })
            }
        }
    }
}
