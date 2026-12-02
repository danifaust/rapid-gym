package br.com.treino.data.timer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import br.com.treino.R
import java.io.File
import java.io.FileNotFoundException

/** Public read-only access to one bundled, nonprivate chime; no user files are exposed. */
class RestSoundProvider : ContentProvider() {
    override fun onCreate() = true

    private fun checked(uri: Uri): Context {
        val app=requireNotNull(context)
        if(uri!=RestSoundProvider.uri(app)) throw FileNotFoundException("Unknown sound")
        return app
    }

    override fun getType(uri: Uri): String { checked(uri);return "audio/wav" }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val app=checked(uri)
        if(mode!="r") throw FileNotFoundException("Read-only sound")
        return ParcelFileDescriptor.open(materialize(app),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val descriptor=openFile(uri,mode)
        return AssetFileDescriptor(descriptor,0,descriptor.statSize)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val app=checked(uri)
        val columns=projection ?: arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {addRow(columns.map {when(it) {
            OpenableColumns.DISPLAY_NAME,"title"->br.com.treino.ui.localization.AppLocales.wrap(app).getString(R.string.rest_chime_name)
            OpenableColumns.SIZE->materialize(app).length()
            else->null
        }})}
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read-only sound")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only sound")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only sound")

    companion object {
        private const val NAME="rest_chime_v1.wav"
        fun uri(context: Context): Uri = Uri.parse("content://${context.packageName}.rest-sound/$NAME")

        /** Stable across APK resource-table changes; restore automatically after file cleanup. */
        @Synchronized internal fun materialize(context: Context): File {
            val folder=File(context.filesDir,"rest_notification_audio").apply {check(isDirectory || mkdirs())}
            val target=File(folder,NAME)
            if(target.isFile && target.length()>0)return target
            val temporary=File.createTempFile("rest-chime-",".tmp",folder)
            try {
                context.resources.openRawResource(R.raw.rest_chime).use {input->temporary.outputStream().use {input.copyTo(it)}}
                check(temporary.renameTo(target)) {"Unable to prepare chime"}
            } finally {temporary.delete()}
            return target
        }
    }
}
