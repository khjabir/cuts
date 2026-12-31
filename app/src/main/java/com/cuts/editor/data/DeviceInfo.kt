package com.cuts.editor.data

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import com.cuts.editor.BuildConfig
import kotlin.math.roundToInt

/** How much phone there is to work with. Decided once; it cannot change while the app runs. */
enum class DeviceTier { LOW, STANDARD }

/** Facts about the phone: for sizing the preview, and for bug reports. */
object DeviceInfo {

    /** Total memory in megabytes. */
    fun memoryMb(context: Context): Int {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return (info.totalMem / (1024 * 1024)).toInt()
    }

    fun tier(context: Context): DeviceTier {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return tierFor(memoryMb(context), manager.isLowRamDevice)
    }

    /**
     * A phone sold as "4 GB" reports a little under that, so the line sits at 4.5 GB: everything
     * marketed as 4 GB or less is treated as short of memory.
     */
    fun tierFor(memoryMb: Int, lowRamFlag: Boolean): DeviceTier =
        if (lowRamFlag || memoryMb <= LOW_MEMORY_MB) DeviceTier.LOW else DeviceTier.STANDARD

    fun summary(context: Context): String = buildString {
        appendLine("App: Cuts ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
        if (Build.VERSION.SDK_INT >= 31) appendLine("Chip: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Memory: ${(memoryMb(context) / 1024f * 10).roundToInt() / 10f} GB, tier ${tier(context)}")
        append("Video codecs: ${codecs()}")
    }

    /** Hardware and software video codecs for the formats Cuts reads and writes. */
    private fun codecs(): String = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { info -> info.supportedTypes.any { it == "video/avc" || it == "video/hevc" } }
            .joinToString(", ") { info ->
                val role = if (info.isEncoder) "enc" else "dec"
                val kind = if (info.isHardwareAccelerated) "hw" else "sw"
                "${info.name} ($role, $kind)"
            }
    }.getOrDefault("unknown")

    private const val LOW_MEMORY_MB = 4_608
}
