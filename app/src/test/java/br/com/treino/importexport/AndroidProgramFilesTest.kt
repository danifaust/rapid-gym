package br.com.treino.importexport

import android.app.Application
import android.content.Context
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class AndroidProgramFilesTest {
    @Test fun programDocumentsRoundtripAndSharingCannotExposePrivateAppFiles() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = AndroidProgramFiles(context)
        val json = files.readExample()
        val uri = files.prepareShare("Treino / A", json)
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.program-files", uri.authority)
        assertTrue(uri.lastPathSegment!!.endsWith(".json"))
        assertEquals(json, files.read(uri))
        // Keep one application context: FileProvider caches its canonical roots for the process lifetime.
        files.write(uri, "Máquina")
        assertEquals("Máquina", files.read(uri))
        assertEquals("Treino _ A.json", programFileName("Treino / A"))
        assertThrows(IllegalArgumentException::class.java) {
            FileProvider.getUriForFile(context, "${context.packageName}.program-files", File(context.filesDir, "private.db"))
        }
    }

}
