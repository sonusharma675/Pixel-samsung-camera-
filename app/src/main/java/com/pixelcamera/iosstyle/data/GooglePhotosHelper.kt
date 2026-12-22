package com.pixelcamera.iosstyle.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Opens captured photos and videos directly in Google Photos with graceful fallback
 * to the system Gallery/viewer when Google Photos isn't installed.
 */
object GooglePhotosHelper {
    private const val GOOGLE_PHOTOS_PACKAGE = "com.google.android.apps.photos"

    fun openMedia(context: Context, uri: Uri, mimeType: String) {
        val photosIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            setPackage(GOOGLE_PHOTOS_PACKAGE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedPhotos = runCatching {
            context.startActivity(photosIntent)
            true
        }.getOrDefault(false)

        if (!launchedPhotos) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(Intent.createChooser(fallbackIntent, "Open photo"))
            }.onFailure {
                Toast.makeText(context, "No gallery app available to open media", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
