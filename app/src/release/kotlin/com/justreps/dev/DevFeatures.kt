package com.justreps.dev

import android.content.Context
import com.justreps.core.params.DetectorParams
import com.justreps.core.session.SessionState
import com.justreps.session.SessionRecorder

/** Release build: no diagnostics, default parameters, no recording. */
object DevFeatures {
    const val ENABLED = false
    fun detectorParams(context: Context): DetectorParams = DetectorParams()
    fun createRecorder(context: Context, state: SessionState): SessionRecorder? = null
}
