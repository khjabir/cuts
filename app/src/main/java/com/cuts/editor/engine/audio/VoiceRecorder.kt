package com.cuts.editor.engine.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the microphone to an AAC .m4a file for voice-overs. */
class VoiceRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var target: File? = null

    fun start(file: File): Boolean {
        stop()
        return try {
            @Suppress("DEPRECATION")
            val created = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioSamplingRate(48_000)
            created.setAudioEncodingBitRate(160_000)
            created.setAudioChannels(1)
            created.setOutputFile(file.absolutePath)
            created.prepare()
            created.start()
            recorder = created
            target = file
            true
        } catch (e: Exception) {
            runCatching { recorder?.release() }
            recorder = null
            target = null
            file.delete()
            false
        }
    }

    /** Stops and returns the recording, or null if nothing usable was captured. */
    fun stop(): File? {
        val active = recorder ?: return null
        val file = target
        recorder = null
        target = null
        val ok = runCatching { active.stop() }.isSuccess
        runCatching { active.release() }
        return if (ok && file != null && file.length() > 0) file else {
            file?.delete()
            null
        }
    }
}
