package br.com.treino.data

import android.Manifest
import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import br.com.treino.R
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28,35],application=Application::class)
class RestSoundMigrationTest {
    private val context get()=ApplicationProvider.getApplicationContext<Application>()
    private val manager get()=context.getSystemService(NotificationManager::class.java)
    @Before fun setup() {
        if(Build.VERSION.SDK_INT>=33)Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM,5,0)
    }
    private fun lock(channel: NotificationChannel,fields: Int) {
        ReflectionHelpers.callInstanceMethod<Unit>(channel,"lockFields",ReflectionHelpers.ClassParameter.from(Integer.TYPE,fields))
    }
    @Test fun silentAppCreatedLegacyChannelsRecoverTheChimeWhenUserChoiceMetadataIsAvailable() {
        manager.createNotificationChannel(NotificationChannel("rest_alarm_v1_1_1","Old",NotificationManager.IMPORTANCE_HIGH).apply {setSound(null,null)})
        manager.createNotificationChannel(NotificationChannel("rest_heads_up_v1","Old visual",NotificationManager.IMPORTANCE_LOW))
        val channel=RestNotifications(context).ensureChannel(AppSettings())
        if(Build.VERSION.SDK_INT>=30) {
            assertEquals(RestSoundProvider.uri(context),channel.sound)
            assertEquals(NotificationManager.IMPORTANCE_HIGH,channel.importance)
        } else {
            assertNull(channel.sound)
            assertEquals(NotificationManager.IMPORTANCE_LOW,channel.importance)
        }
        assertEquals(AudioAttributes.USAGE_ALARM,channel.audioAttributes.usage)
    }
    @Test fun explicitAndroidMuteAndBlockedImportanceRemainInEffect() {
        val old=NotificationChannel("rest_alarm_v1_1_1","Old",NotificationManager.IMPORTANCE_LOW).apply {setSound(null,null)}
        lock(old,4 or 32) // Framework USER_LOCKED_IMPORTANCE and USER_LOCKED_SOUND.
        manager.createNotificationChannel(old)
        val output=RestNotifications(context)
        val channel=output.ensureChannel(AppSettings())
        assertNull(channel.sound);assertEquals(NotificationManager.IMPORTANCE_LOW,channel.importance)
        assertEquals(R.string.rest_sound_channel_quiet,output.soundIssue(AppSettings()))
    }
    @Test fun userChosenExternalToneIsPreservedWhileOwnObsoleteResourceUriIsReplaced() {
        val chosen=Uri.parse("content://settings/system/alarm_alert")
        val old=NotificationChannel("rest_alarm_v1_1_1","Old",NotificationManager.IMPORTANCE_HIGH).apply {setSound(chosen,null)}
        lock(old,32);manager.createNotificationChannel(old)
        assertEquals(chosen,RestNotifications(context).ensureChannel(AppSettings()).sound)
        val own=NotificationChannel("rest_alarm_v1_1_0","Old app sound",NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(Uri.parse("android.resource://${context.packageName}/99999999"),null)
        }
        lock(own,32);manager.createNotificationChannel(own)
        assertEquals(RestSoundProvider.uri(context),RestNotifications(context).ensureChannel(AppSettings(vibrationEnabled=false)).sound)
    }
    @Test fun anAlreadyMutedCurrentChannelReportsTheRealCauseInsteadOfClaimingAudibleSuccess()=runBlocking {
        val output=RestNotifications(context)
        val muted=NotificationChannel(output.channelId(AppSettings()),"Muted",NotificationManager.IMPORTANCE_HIGH).apply {setSound(null,null)}
        lock(muted,32);manager.createNotificationChannel(muted)
        val result=output.play(AppSettings())
        assertFalse(result.sounded)
        assertEquals(R.string.rest_sound_channel_muted,output.soundIssue(AppSettings()))
        assertTrue(RestAlertStatus.summary(context)!!.contains(context.getString(R.string.rest_sound_channel_muted)))
        assertNotNull(Shadows.shadowOf(manager).allNotifications.single())
    }
    @Test fun stableProviderReadsOnlyTheBundledWaveformAndRestoresItsFile() {
        val uri=RestSoundProvider.uri(context)
        val expected=context.resources.openRawResource(R.raw.rest_chime).use {it.readBytes()}
        val actual=context.contentResolver.openInputStream(uri)!!.use {it.readBytes()}
        assertArrayEquals(expected,actual)
        assertEquals("RIFF",String(actual.take(4).toByteArray(),Charsets.US_ASCII))
        assertEquals("audio/wav",context.contentResolver.getType(uri))
        assertTrue(RestSoundProvider.materialize(context).delete())
        assertArrayEquals(expected,context.contentResolver.openInputStream(uri)!!.use {it.readBytes()})
        val provider=Robolectric.setupContentProvider(RestSoundProvider::class.java,"${context.packageName}.rest-sound")
        assertThrows(java.io.FileNotFoundException::class.java) {provider.openFile(uri,"rw")}
        assertThrows(java.io.FileNotFoundException::class.java) {provider.openFile(uri.buildUpon().path("/../databases/treino.db").build(),"r")}
        assertThrows(UnsupportedOperationException::class.java) {provider.delete(uri,null,null)}
    }
}
