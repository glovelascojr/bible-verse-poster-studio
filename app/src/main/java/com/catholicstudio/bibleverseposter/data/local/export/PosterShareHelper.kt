package com.catholicstudio.bibleverseposter.data.local.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

class PosterShareHelper(
    private val context: Context
) {
    val fileProviderAuthority: String
        get() = "${context.packageName}.fileprovider"

    fun getShareContentUri(file: File): Uri? {
        if (!isShareableFile(file)) return null
        return FileProvider.getUriForFile(context, fileProviderAuthority, file)
    }

    fun createShareChooserIntent(
        file: File,
        title: String,
        reference: String,
        chooserTitle: String,
        attributionText: String? = null
    ): Intent? {
        val contentUri = getShareContentUri(file) ?: return null
        val baseText = if (reference.isNotBlank()) "$reference — $title" else title
        val shareText = if (!attributionText.isNullOrBlank()) {
            "$baseText\n\n$attributionText"
        } else {
            baseText
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, shareText)
            clipData = ClipData.newRawUri(title, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun createViewImageIntent(uri: Uri): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun isShareableFile(file: File?): Boolean {
        return file != null && file.exists() && file.isFile && file.canRead() && file.length() > 0L
    }
}
