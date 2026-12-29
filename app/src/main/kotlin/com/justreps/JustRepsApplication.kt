package com.justreps

import android.app.Application
import com.justreps.data.FileSnapshotStore
import com.justreps.data.SettingsRepository
import com.justreps.dev.DevFeatures
import com.justreps.haptics.HapticFeedbackManager
import com.justreps.sensors.AndroidClock
import com.justreps.sensors.SensorManagerAdapter
import com.justreps.session.WorkoutSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/** Holds the app-wide singletons (a tiny manual DI container; the app is small enough). */
class JustRepsApplication : Application() {
    lateinit var settings: SettingsRepository
        private set
    lateinit var sensors: SensorManagerAdapter
        private set
    lateinit var haptics: HapticFeedbackManager
        private set
    lateinit var sessionManager: WorkoutSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        sensors = SensorManagerAdapter(this)
        haptics = HapticFeedbackManager(this)
        val engineThread = Executors.newSingleThreadExecutor { r ->
            Thread(r, "justreps-engine").apply { priority = Thread.MAX_PRIORITY - 1 }
        }.asCoroutineDispatcher()
        sessionManager = WorkoutSessionManager(
            clock = AndroidClock,
            source = sensors,
            haptics = haptics,
            store = FileSnapshotStore(filesDir),
            engineDispatcher = engineThread,
            ioDispatcher = Dispatchers.IO.limitedParallelism(1),
            paramsProvider = { DevFeatures.detectorParams(this) },
            recorderFactory = { state -> DevFeatures.createRecorder(this, state) },
        )
    }
}
