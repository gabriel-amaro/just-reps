package com.justreps.data

import android.util.AtomicFile
import com.justreps.session.SessionSnapshot
import com.justreps.session.SnapshotStore
import kotlinx.serialization.json.Json
import java.io.File

/** Persists the running session as JSON with atomic replace, so a crash never leaves half a file. */
class FileSnapshotStore(dir: File) : SnapshotStore {
    private val file = AtomicFile(File(dir, "session.json"))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    override fun save(snapshot: SessionSnapshot) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(SessionSnapshot.serializer(), snapshot).toByteArray())
            file.finishWrite(out)
        } catch (t: Throwable) {
            file.failWrite(out)
        }
    }

    @Synchronized
    override fun load(): SessionSnapshot? = try {
        if (!file.baseFile.exists()) null
        else json.decodeFromString(SessionSnapshot.serializer(), String(file.readFully()))
    } catch (t: Throwable) {
        null
    }

    @Synchronized
    override fun clear() {
        file.delete()
    }
}
