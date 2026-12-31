package com.cuts.editor.ui.common

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

/** What is said when a phone has nothing that can show the picker a tool needs. */
const val NO_PICKER = "This phone has no app for choosing files"

/**
 * Opens one of Android's pickers. A few phones have none (cut-down systems, some work
 * profiles). There the request used to close the app; now it is answered with [onMissing].
 */
fun <I> ActivityResultLauncher<I>.open(input: I, onMissing: () -> Unit) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        onMissing()
    }
}
