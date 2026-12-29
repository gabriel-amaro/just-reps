package com.justreps.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.justreps.data.Settings
import com.justreps.ui.screens.AdvancedSettingsScreen
import com.justreps.ui.screens.CalibrationScreen
import com.justreps.ui.screens.CustomRestScreen
import com.justreps.ui.screens.HomeScreen
import com.justreps.ui.screens.RestPickerScreen
import com.justreps.ui.screens.SummaryScreen
import com.justreps.ui.screens.WorkoutScreen

private object Routes {
    const val HOME = "home"
    const val REST = "rest"
    const val CUSTOM_REST = "rest/custom"
    const val SETTINGS = "settings"
    const val CALIBRATE = "settings/calibrate"
}

/**
 * Top level: setup screens when idle, the workout while one runs (not swipe-dismissable: leaving it
 * just sends the app to the background, the session keeps running), the summary when it ends.
 */
@Composable
fun AppRoot(ambient: Boolean, onLeave: () -> Unit, vm: WorkoutViewModel = viewModel()) {
    val session by vm.session.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val current = session

    AppScaffold {
        when {
            current != null && current.isEnded -> SummaryScreen(current, onDone = vm::dismissSummary)
            current != null -> {
                BackHandler(onBack = onLeave)
                WorkoutScreen(
                    state = current,
                    ambient = ambient,
                    repPulses = vm.repPulses,
                    onCommand = vm::command,
                    onSwitchMode = vm::switchMode,
                )
            }
            else -> SetupNavigation(vm, settings ?: Settings())
        }
    }
}

@Composable
private fun SetupNavigation(vm: WorkoutViewModel, settings: Settings) {
    val nav = rememberSwipeDismissableNavController()
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.markNotificationAsked()
        vm.start() // start either way; the notification is a convenience, not a requirement
    }
    val startWorkout = {
        val needsAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !settings.notificationPermissionAsked
        if (needsAsk) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.start()
    }

    SwipeDismissableNavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                settings = settings,
                canStart = vm.hasAccelerometer,
                onRest = { nav.navigate(Routes.REST) },
                onToggleMode = { vm.toggleMode() },
                onStart = startWorkout,
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.REST) {
            RestPickerScreen(
                current = settings.restSeconds,
                onPick = { vm.setRest(it); nav.popBackStack() },
                onCustom = { nav.navigate(Routes.CUSTOM_REST) },
            )
        }
        composable(Routes.CUSTOM_REST) {
            CustomRestScreen(
                initial = settings.restSeconds,
                onSave = { vm.setRest(it); nav.popBackStack(Routes.HOME, inclusive = false) },
            )
        }
        composable(Routes.SETTINGS) {
            AdvancedSettingsScreen(
                settings = settings,
                onSensitivity = { vm.setSensitivity(it) },
                onRepHaptics = { vm.setRepHaptics(it) },
                onCalibrate = { nav.navigate(Routes.CALIBRATE) },
                onResetCalibration = { vm.saveCalibration(null) },
            )
        }
        composable(Routes.CALIBRATE) {
            CalibrationScreen(
                onSaved = { vm.saveCalibration(it) },
                onDone = { nav.popBackStack() },
            )
        }
    }
}
