package com.justreps.ui

import com.justreps.data.Settings
import com.justreps.ui.screens.pickerTimeToRestSeconds
import com.justreps.ui.screens.restSecondsToPickerTime
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class RestPickerTest {

    @Test fun `fresh install defaults to two minutes`() {
        assertEquals(120, Settings().restSeconds)
        assertEquals(LocalTime.of(0, 2, 0), restSecondsToPickerTime(Settings().restSeconds))
    }

    @Test fun `setting maps to minutes and seconds`() {
        assertEquals(LocalTime.of(0, 1, 35), restSecondsToPickerTime(95))
        assertEquals(LocalTime.of(0, 10, 0), restSecondsToPickerTime(600))
    }

    @Test fun `out of range settings open at the nearest valid value`() {
        assertEquals(LocalTime.of(0, 0, 10), restSecondsToPickerTime(0))
        assertEquals(LocalTime.of(0, 59, 59), restSecondsToPickerTime(7200))
    }

    @Test fun `picked time becomes seconds`() {
        assertEquals(95, pickerTimeToRestSeconds(LocalTime.of(0, 1, 35)))
        assertEquals(Settings.REST_MAX_SECONDS, pickerTimeToRestSeconds(LocalTime.of(0, 59, 59)))
    }

    @Test fun `zero and too-short picks become the minimum`() {
        assertEquals(Settings.REST_MIN_SECONDS, pickerTimeToRestSeconds(LocalTime.of(0, 0, 0)))
        assertEquals(Settings.REST_MIN_SECONDS, pickerTimeToRestSeconds(LocalTime.of(0, 0, 3)))
        assertEquals(10, pickerTimeToRestSeconds(LocalTime.of(0, 0, 10)))
    }

    @Test fun `round trip keeps every valid value`() {
        for (s in Settings.REST_MIN_SECONDS..Settings.REST_MAX_SECONDS) {
            assertEquals(s, pickerTimeToRestSeconds(restSecondsToPickerTime(s)))
        }
    }
}
