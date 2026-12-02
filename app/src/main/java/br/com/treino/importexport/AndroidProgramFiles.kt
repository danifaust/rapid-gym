package br.com.treino.importexport

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import br.com.treino.importexport.importer.MAX_PROGRAM_BYTES
import br.com.treino.importexport.schema.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.File
import java.util.UUID
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidProgramFiles(private val context: Context) {
    suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open document")
        stream.use(::readBoundedProgram)
    }
    suspend fun readExample(): String = withContext(Dispatchers.IO) {
        context.assets.open("treino-abc.program.v1.json").use(::readBoundedProgram)
    }
    suspend fun write(uri: Uri, json: String) = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write document")
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
    }
    suspend fun prepareShare(name: String, json: String): Uri = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "shared-programs/${UUID.randomUUID()}")
        if (!directory.mkdirs()) throw IOException("Cannot create share cache")
        val file = File(directory, programFileName(name))
        file.writeText(json, Charsets.UTF_8)
        FileProvider.getUriForFile(context, "${context.packageName}.program-files", file)
    }
}

fun programFileName(name: String): String = name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").take(80).ifBlank { "program" } + ".json"

fun readBoundedProgram(stream: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val size = stream.read(buffer)
        if (size < 0) break
        if (output.size() + size > MAX_PROGRAM_BYTES) throw ImportValidationException(ImportIssue.TOO_LARGE)
        output.write(buffer, 0, size)
    }
    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(output.toByteArray())).toString()
}
