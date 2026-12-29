package com.justreps.ui

import com.justreps.data.Settings
import com.justreps.ui.screens.pickerIndexToTargetReps
import com.justreps.ui.screens.targetProgress
import com.justreps.ui.screens.targetRepsToPickerIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepsPickerTest {

    @Test fun `fresh install defaults to ten reps`() {
        assertEquals(10, Settings().targetReps)
        assertEquals(10, Settings().targetOrNull)
        assertEquals(10, targetRepsToPickerIndex(Settings().targetReps))
    }

    @Test fun `option zero is off and option n is n reps`() {
        assertEquals(Settings.TARGET_OFF, pickerIndexToTargetReps(0))
        assertEquals(1, pickerIndexToTargetReps(1))
        assertEquals(50, pickerIndexToTargetReps(50))
        assertEquals(0, targetRepsToPickerIndex(Settings.TARGET_OFF))
        assertEquals(12, targetRepsToPickerIndex(12))
    }

    @Test fun `out of range values are clamped`() {
        assertEquals(Settings.TARGET_OFF, targetRepsToPickerIndex(-3))
        assertEquals(Settings.TARGET_MAX_REPS, targetRepsToPickerIndex(99))
        assertEquals(Settings.TARGET_OFF, pickerIndexToTargetReps(-1))
        assertEquals(Settings.TARGET_MAX_REPS, pickerIndexToTargetReps(51))
    }

    @Test fun `off means no target for the workout`() {
        assertNull(Settings(targetReps = Settings.TARGET_OFF).targetOrNull)
        assertNull(Settings(targetReps = -5).targetOrNull)
        assertEquals(Settings.TARGET_MAX_REPS, Settings(targetReps = 80).targetOrNull)
    }

    @Test fun `round trip keeps every option`() {
        for (i in 0..Settings.TARGET_MAX_REPS) {
            assertEquals(i, targetRepsToPickerIndex(pickerIndexToTargetReps(i)))
        }
    }

    @Test fun `progress ring fills up to the target and stays full past it`() {
        assertEquals(0f, targetProgress(0, 10), 1e-6f)
        assertEquals(0.7f, targetProgress(7, 10), 1e-6f)
        assertEquals(1f, targetProgress(10, 10), 1e-6f)
        assertEquals(1f, targetProgress(13, 10), 1e-6f)
        assertEquals(0f, targetProgress(5, 0), 1e-6f)
    }
}
