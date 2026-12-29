package com.justreps

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI smoke test on a Wear emulator or watch: the whole flow with manual input
 * (start → +1 → end set → rest screen → end workout → summary).
 * Sensor-based counting is covered by JVM tests and the physical protocol.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WorkoutFlowTest {

    @get:Rule(order = 0)
    val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun manualWorkoutFlow() {
        compose.onNodeWithText("Start").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("main-page"), 5_000)

        // Controls page: +1 starts a set, then end it manually.
        compose.onNodeWithTag("main-page").performTouchInput { swipeLeft() }
        compose.waitUntilAtLeastOneExists(hasTestTag("plus"), 5_000)
        compose.onNodeWithTag("plus").performClick()
        compose.onNodeWithTag("plus").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("end-set"), 5_000)
        compose.onNodeWithTag("end-set").performClick()

        // Back to the main page: the rest countdown is shown.
        compose.onNodeWithTag("plus").performTouchInput { swipeRight() }
        compose.waitUntilAtLeastOneExists(hasTestTag("rest-time"), 5_000)
        compose.waitUntilAtLeastOneExists(hasText("LAST 2 REPS", substring = true), 5_000)

        // End the workout from the controls page.
        compose.onNodeWithTag("main-page").performTouchInput { swipeLeft() }
        compose.waitUntilAtLeastOneExists(hasTestTag("end-workout"), 5_000)
        compose.onNodeWithTag("end-workout").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("confirm-end"), 5_000)
        compose.onNodeWithTag("confirm-end").performClick()

        compose.waitUntilAtLeastOneExists(hasTestTag("summary"), 5_000)
        compose.onNodeWithTag("summary").performScrollToNode(hasText("Reps per set"))
        compose.onNodeWithText("Done").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start"), 5_000)
    }
}
