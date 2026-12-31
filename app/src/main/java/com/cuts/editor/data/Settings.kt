package com.cuts.editor.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The few choices that belong to the app, not to a project. */
class Settings(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _copyOnImport = MutableStateFlow(prefs.getBoolean(KEY_COPY, false))

    /** Keep a private copy of everything imported, so a draft survives a gallery clean-up. */
    val copyOnImport: StateFlow<Boolean> = _copyOnImport

    fun setCopyOnImport(value: Boolean) {
        _copyOnImport.value = value
        prefs.edit { putBoolean(KEY_COPY, value) }
    }

    private val _guide = MutableStateFlow(prefs.getString(KEY_GUIDE, null).orEmpty())

    /** Name of the safe-zone guide drawn over vertical previews; empty for none. */
    val guide: StateFlow<String> = _guide

    fun setGuide(name: String) {
        _guide.value = name
        prefs.edit { putString(KEY_GUIDE, name) }
    }

    /** The language pack and language last used for captions, offered again next time. */
    var speechPack: String
        get() = prefs.getString(KEY_SPEECH_PACK, null).orEmpty()
        set(value) = prefs.edit { putString(KEY_SPEECH_PACK, value) }

    /** A language code, or empty for "work it out". */
    var speechLanguage: String?
        get() = prefs.getString(KEY_SPEECH_LANGUAGE, null)
        set(value) = prefs.edit { putString(KEY_SPEECH_LANGUAGE, value) }

    private val _textStyles = MutableStateFlow(prefs.getString(KEY_TEXT_STYLES, null).orEmpty())

    /** Text styles the person has saved, as JSON; see [com.cuts.editor.model.SavedTextStyle]. */
    val textStyles: StateFlow<String> = _textStyles

    fun setTextStyles(json: String) {
        _textStyles.value = json
        prefs.edit { putString(KEY_TEXT_STYLES, json) }
    }

    /** Android shows its notification prompt at most twice; ask once, at the first export. */
    var askedForNotifications: Boolean
        get() = prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)
        set(value) = prefs.edit { putBoolean(KEY_ASKED_NOTIFICATIONS, value) }

    private companion object {
        const val KEY_COPY = "copy_on_import"
        const val KEY_GUIDE = "guide"
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
        const val KEY_SPEECH_PACK = "speech_pack"
        const val KEY_SPEECH_LANGUAGE = "speech_language"
        const val KEY_TEXT_STYLES = "text_styles"
    }
}
