package dev.omalauncher.ui.voice

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

internal fun shareFile(
    context: Context,
    file: File,
) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal fun shareText(
    context: Context,
    name: String,
    text: String,
) {
    val file = File(File(context.cacheDir, "share"), name)
    runCatching {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }.onSuccess { shareFile(context, file) }
}
