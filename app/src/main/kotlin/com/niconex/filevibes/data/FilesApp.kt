package com.niconex.filevibes.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import com.niconex.filevibes.fs.Loc

internal const val DISKS = "com.android.externalstorage.documents"
private const val DOWNLOADS = "com.android.providers.downloads.documents"

/** The folder another app asks to see, or null when it is not on a disk of this device. */
fun Mounts.asked(intent: Intent): Loc? {
    val downloads = Loc(Mounts.PRIMARY, "/${Environment.DIRECTORY_DOWNLOADS}")
    if (intent.action == DownloadManager.ACTION_VIEW_DOWNLOADS) return downloads
    // Roots end in "primary", folders in "primary:Music/Live".
    val id = intent.data?.lastPathSegment ?: return null
    return when (intent.data?.authority) {
        DOWNLOADS -> if (id.startsWith("raw:")) locate(id.removePrefix("raw:")) else downloads
        DISKS -> diskFolder(id)?.takeIf { this[it.mount] != null }
        else -> null
    }
}

fun diskFolder(id: String): Loc? {
    val steps = id.substringAfter(':', "").split('/').filter { it.isNotEmpty() }
    if (".." in steps) return null
    return when (val disk = id.substringBefore(':')) {
        // Android's name for the documents folder.
        "home" -> Loc(Mounts.PRIMARY, "/" + (listOf(Environment.DIRECTORY_DOCUMENTS) + steps).joinToString("/"))
        else -> Loc(disk, "/" + steps.joinToString("/"))
    }
}

/**
 * Android has no setting for the files app. The nearest is the app that opens folders, which people choose
 * when more than one can.
 */
class FilesApp(private val context: Context) {
    private val folder = Intent(Intent.ACTION_VIEW).setDataAndType(DocumentsContract.buildDocumentUri(DISKS, "primary:"), DocumentsContract.Document.MIME_TYPE_DIR)

    private fun able(intent: Intent) = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo }

    /** The app that was chosen for always, if any: until then Android names its own dialog. */
    private fun chosen() = context.packageManager.resolveActivity(folder, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        ?.takeIf { name -> able(folder).any { it.packageName == name } }

    fun isOurs() = chosen() == context.packageName

    /** Brings up Android's dialog, or the page where an earlier choice is taken back. */
    fun choose() = context.startActivity(
        chosen()?.let { Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", it, null)) } ?: folder,
    )

    /** Passes on what only another files app can open, such as the folder of a cloud drive. */
    fun handOn(intent: Intent): Boolean {
        // Only the address goes on. The sender's flags would hand out our own access, to our files and to those of apps that trust us.
        val clean = Intent(intent.action).setDataAndType(intent.data, intent.type)
        val other = able(clean).firstOrNull { it.packageName != context.packageName } ?: return false
        return runCatching { context.startActivity(clean.setClassName(other.packageName, other.name)) }.isSuccess
    }
}
