package br.com.treino.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import br.com.treino.domain.model.AppSettings
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.settings.SettingsScreen
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.FichaRestBar
import br.com.treino.ui.workout.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w360dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RestSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun masterSwitchHidesRestControlsAndPreservesSoundChoicesWithLargeText() {
        var settings by mutableStateOf(AppSettings(timerSoundEnabled = false))
        var scale by mutableFloatStateOf(1f)
        var testsRequested = 0
        var popupRequested = 0
        compose.setContent {
            TreinoTheme(true) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                    SettingsScreen(settings, false, {}, {}, {}, {}, onRestTimer = { settings = settings.copy(restTimerEnabled = it) }, notificationsAllowed = false, onBackgroundTest = { testsRequested++ }, onPopup = { popupRequested++ })
                }
            }
        }
        for (fontScale in listOf(1f, 2f)) {
            compose.runOnIdle { scale = fontScale }
            compose.onNodeWithText("Timer de descanso").performScrollTo().assertIsOn().performClick()
            compose.onNodeWithText("Timer de descanso").assertIsOff()
            compose.onNodeWithTag("test_rest_alert").assertDoesNotExist()
            compose.onNodeWithTag("test_background_rest").assertDoesNotExist()
            compose.onNodeWithTag("configure_rest_popup").assertDoesNotExist()
            compose.onNodeWithTag("allow_background_alerts").assertDoesNotExist()
            compose.onNodeWithText("Desligado").assertIsDisplayed()
            compose.onNodeWithText("Timer de descanso").performClick()
            compose.onNodeWithText("Timer de descanso").assertIsOn()
            compose.onNodeWithText("Som ao terminar o descanso").performScrollTo().assertIsOff()
            compose.onNodeWithTag("rest_diagnostics_entry").performScrollTo().performClick()
            compose.onNodeWithTag("test_background_rest").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Entendi").performClick()
            compose.onNodeWithTag("rest_permissions_entry").performScrollTo().performClick()
            compose.onNodeWithTag("allow_background_alerts").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("configure_rest_popup").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Entendi").performClick()
        }
        org.junit.Assert.assertEquals(2, testsRequested)
        org.junit.Assert.assertEquals(2, popupRequested)
    }

    @Test fun disabledRestDisplaysProgressWithoutTheStaleCountdownOrSkipAction() {
        val session = BackupFixture.document(true).sessions.first().model()
        val state = WorkoutUiState(session = session, now = BackupFixture.at, settings = AppSettings(restTimerEnabled = false))
        compose.setContent { TreinoTheme(true) {
            Column { FichaRestBar(session, state, 1, 3, onAdjust = {}, onSkip = {}, onNext = {}, onFinish = {}) }
        } }
        compose.onNodeWithTag("rest_bar").assertIsDisplayed()
        compose.onNodeWithContentDescription("Aumentar descanso em 30 segundos").assertDoesNotExist()
        compose.onNodeWithContentDescription("Diminuir descanso em 30 segundos").assertDoesNotExist()
        compose.onNodeWithText("01:00").assertDoesNotExist()
    }
    @Test fun mutedChannelIsExplainedOnDemandAndOffersItsAndroidSoundSettings() {
        var opened=0
        compose.setContent {TreinoTheme(true) {SettingsScreen(AppSettings(),false,{},{},{},{},
            onPopup={opened++},soundIssue=br.com.treino.R.string.rest_sound_channel_muted)}}
        compose.onNodeWithText("O som está desativado neste canal",substring=true).assertDoesNotExist()
        compose.onNodeWithTag("rest_diagnostics_entry").performScrollTo().performClick()
        compose.onNodeWithText("O som está desativado neste canal",substring=true).assertIsDisplayed()
        compose.onNodeWithTag("configure_rest_sound").performScrollTo().performClick()
        org.junit.Assert.assertEquals(1,opened)
    }
}
