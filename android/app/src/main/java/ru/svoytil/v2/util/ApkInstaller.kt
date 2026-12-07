package ru.svoytil.v2.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Установка APK через FileProvider + ACTION_VIEW (06 §9).
 * Требует разрешения REQUEST_INSTALL_PACKAGES («установка из неизвестных источников»).
 */
object ApkInstaller {

    fun install(context: Context, apkPath: String) {
        val file = File(apkPath)
        val uri: Uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
