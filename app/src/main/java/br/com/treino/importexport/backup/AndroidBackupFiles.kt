package br.com.treino.importexport.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidBackupFiles(private val context: Context) {
    private val metadata = context.getSharedPreferences("backup_metadata", Context.MODE_PRIVATE)
    fun lastBackupAt(): java.time.Instant? = metadata.getString("last_saved_at", null)?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }

    suspend fun read(uri: Uri): BackupDocument = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open backup")
        stream.use { BackupCodec.decode(readBackupText(it)) }
    }
    suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write backup")
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
        metadata.edit(commit = true) { putString("last_saved_at", java.time.Instant.now().toString()) }
        Unit
    }
}
fun readBackupText(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (output.size() + count > MAX_BACKUP_BYTES) throw BackupException(BackupIssue.TOO_LARGE)
        output.write(buffer, 0, count)
    }
    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString()
}
