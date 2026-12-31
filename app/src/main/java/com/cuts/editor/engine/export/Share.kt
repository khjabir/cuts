package com.cuts.editor.engine.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.cuts.editor.BuildConfig

/**
 * Hands finished files to other apps. Files live in MediaStore, so a read grant on the content
 * URI is all the receiving app needs; no FileProvider and no storage permission.
 */
object Share {

    /** Opens [destination]'s own app with the files attached. Returns false if it isn't installed. */
    fun toApp(context: Context, destination: Destination, files: List<Uri>): Boolean {
        val pkg = destination.packageName ?: return false
        if (files.isEmpty()) return false

        // Instagram's dedicated Reels intent opens the Reels composer directly, but only works
        // for apps registered with Meta. Without an app id we use the regular share intent,
        // which lands on Instagram's own "Reel / Story / Feed" chooser.
        if (destination == Destination.INSTAGRAM_REELS && BuildConfig.META_APP_ID.isNotBlank() && files.size == 1) {
            val reel = Intent("com.instagram.share.ADD_TO_REEL").apply {
                setPackage(pkg)
                putExtra("com.instagram.platform.extra.APPLICATION_ID", BuildConfig.META_APP_ID)
                setDataAndType(files.first(), "video/mp4")
                putExtra(Intent.EXTRA_STREAM, files.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (start(context, reel)) return true
        }
        return start(context, sendIntent(files).setPackage(pkg))
    }

    /** The system share sheet. */
    fun toAnywhere(context: Context, files: List<Uri>) {
        if (files.isEmpty()) return
        start(context, Intent.createChooser(sendIntent(files), null))
    }

    fun open(context: Context, file: Uri) {
        start(
            context,
            Intent(Intent.ACTION_VIEW).setDataAndType(file, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private fun sendIntent(files: List<Uri>): Intent {
        val intent = if (files.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, files.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
        }
        intent.type = "video/mp4"
        // ClipData is what actually carries the read grant to the receiving app.
        val clip = ClipData.newRawUri("video", files.first())
        files.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return intent
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
