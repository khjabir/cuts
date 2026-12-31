package com.cuts.editor

import java.io.File
import android.app.Application
import android.content.Context
import com.cuts.editor.data.ProjectBundles
import com.cuts.editor.data.TemplateStore
import com.cuts.editor.data.CrashLog
import com.cuts.editor.data.DeviceInfo
import com.cuts.editor.data.MediaImporter
import com.cuts.editor.data.MediaProbe
import com.cuts.editor.data.ProjectStore
import com.cuts.editor.data.Settings
import com.cuts.editor.data.Thumbnails
import com.cuts.editor.data.Waveforms
import com.cuts.editor.engine.CompositionFactory
import com.cuts.editor.engine.Proxies
import com.cuts.editor.engine.Reverser
import com.cuts.editor.engine.effects.OverlayBitmaps
import com.cuts.editor.engine.export.ExportController
import com.cuts.editor.engine.export.ExportState
import com.cuts.editor.engine.export.Exporter
import com.cuts.editor.engine.speech.Captioner
import com.cuts.editor.engine.speech.PackDownloader
import com.cuts.editor.engine.speech.PackStore
import com.cuts.editor.engine.speech.Recognizer
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Application-wide singletons. The app is small enough that a handful of lazy properties is
 * clearer than a dependency-injection framework.
 */
class CutsApp : Application() {
    /** Outlives any screen; used for saves that must finish even as the editor closes. */
    val appScope = MainScope()

    val store by lazy { ProjectStore(this) }
    val probe by lazy { MediaProbe(this) }
    val thumbnails by lazy { Thumbnails(this, tier) }
    val waveforms by lazy { Waveforms(this) }
    val reverser by lazy { Reverser(this, tier) }
    val packs by lazy { PackStore(this) }
    val recognizer by lazy { Recognizer(this, packs) }
    val downloads by lazy {
        PackDownloader(this, packs, appScope) {
            // The download test serves the real pack files from the computer the emulator runs
            // on, and says so by leaving this file. Only a debug build ever looks for it.
            if (BuildConfig.DEBUG) File(filesDir, "pack_host.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() } else null
        }
    }
    val captioner by lazy { Captioner(this, recognizer, appScope) }
    val overlayBitmaps by lazy { OverlayBitmaps(this) }
    val compositions by lazy { CompositionFactory(overlayBitmaps) }
    val exporter by lazy { Exporter(this, compositions) }

    val settings by lazy { Settings(this) }
    val crashLog by lazy { CrashLog(this) }
    val importer by lazy { MediaImporter(this, store, settings, probe) }
    val tier by lazy { DeviceInfo.tier(this) }
    val proxies by lazy { Proxies(this, appScope, tier) }
    val exports by lazy { ExportController(this, exporter, appScope) }
    val templates by lazy { TemplateStore(this) }
    val bundles by lazy { ProjectBundles(this, store) }

    override fun onCreate() {
        super.onCreate()
        crashLog.install()
        // An export and a stand-in copy both need the phone's hardware codecs; the export wins.
        appScope.launch { exports.state.collect { proxies.paused = it is ExportState.Running } }
    }

    /**
     * Android says memory is short, or that the app has left the screen. Pictures held only to
     * save time are let go; anything still needed is decoded again on demand. An export in
     * progress is not touched: it holds no caches.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < TRIM_MEMORY_RUNNING_LOW) return
        appScope.launch { thumbnails.trim() }
        waveforms.trim()
        // Layers on screen would have to be drawn again at once, so keep them while visible.
        if (level >= TRIM_MEMORY_UI_HIDDEN) overlayBitmaps.trim()
    }
}

val Context.cuts: CutsApp get() = applicationContext as CutsApp
