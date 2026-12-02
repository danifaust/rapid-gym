package br.com.treino.ui.settings

import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import br.com.treino.ui.components.*
import br.com.treino.ui.localization.AppLanguage
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import br.com.treino.R
import br.com.treino.domain.model.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasError: Boolean,
    onVibration: (Boolean) -> Unit,
    onSound: (Boolean) -> Unit,
    onUnit: (WeightUnit) -> Unit,
    onTheme: (AppTheme) -> Unit,
    onTestAlert: () -> Unit = {},
    alertBusy: Boolean = false,
    alertMessage: Int? = null,
    exactAllowed: Boolean = true,
    onExact: () -> Unit = {},
    onData: () -> Unit = {},
    onRestTimer: (Boolean) -> Unit = {},
    notificationsAllowed: Boolean = true,
    onNotifications: () -> Unit = {},
    onBackgroundTest: () -> Unit = {},
    alertStatus: String? = null,
    onPopup: () -> Unit = {},
    popupAllowed: Boolean = true,
    batteryUnrestricted: Boolean = true,
    onBatteryAccess: () -> Unit = {},
    hyperOs: Boolean = false,
    language: AppLanguage = AppLanguage.SYSTEM,
    onLanguage: (AppLanguage) -> Unit = {},
    soundIssue: Int? = null,
) {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var chooseLanguage by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsHeading(stringResource(R.string.ficha_rest_section),onInfo={sheet="rest"})
        SettingSwitch(stringResource(R.string.rest_timer_enabled),settings.restTimerEnabled,onRestTimer)
        if(!settings.restTimerEnabled) Text(stringResource(R.string.rest_short_disabled),style=MaterialTheme.typography.bodySmall)
        if(settings.restTimerEnabled) {
            SettingSwitch(stringResource(R.string.vibration),settings.vibrationEnabled,onVibration)
            SettingSwitch(stringResource(R.string.timer_sound),settings.timerSoundEnabled,onSound)
            ListItem(headlineContent={Text(stringResource(R.string.rest_permissions))},
                supportingContent={Text(stringResource(if(exactAllowed && notificationsAllowed && popupAllowed && batteryUnrestricted && soundIssue==null)R.string.rest_permissions_ready else R.string.rest_permissions_review))},
                trailingContent={IconButton(onClick={sheet="permissions"}) { FichaIcon(R.drawable.ficha_info,stringResource(R.string.information,stringResource(R.string.rest_permissions))) }},
                modifier=Modifier.fillMaxWidth().testTag("rest_permissions_entry").clickable {sheet="permissions"})
            OutlinedButton(onClick={sheet="tests"},modifier=Modifier.fillMaxWidth().testTag("rest_diagnostics_entry")) { Text(stringResource(R.string.rest_tests)) }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text(stringResource(R.string.appearance_section),style=MaterialTheme.typography.titleMedium)
        ListItem(headlineContent={Text(stringResource(R.string.language))},supportingContent={Text(if(language==AppLanguage.SYSTEM)stringResource(R.string.language_system)else language.nativeName)},
            trailingContent={FichaIcon(R.drawable.ficha_arrow_forward,null)},modifier=Modifier.fillMaxWidth().testTag("language_entry").clickable {chooseLanguage=true})
        Text(stringResource(R.string.weight_unit), style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(IntrinsicSize.Min).testTag("unit_options")) {
            WeightUnit.entries.forEachIndexed { index, unit ->
                val description = stringResource(if (unit == WeightUnit.KG) R.string.kilograms else R.string.pounds)
                SegmentedButton(selected = settings.weightUnit == unit, onClick = { onUnit(unit) }, shape = SegmentedButtonDefaults.itemShape(index, 2),
                    modifier = Modifier.fillMaxHeight().heightIn(min = 48.dp).testTag("unit_option_${unit.name}").semantics { contentDescription = description }) {
                    Text(stringResource(if (unit == WeightUnit.KG) R.string.unit_kg else R.string.unit_lb))
                }
            }
        }
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(IntrinsicSize.Min).testTag("theme_options")) {
            AppTheme.entries.forEachIndexed { index, theme ->
                val description = stringResource(when(theme) { AppTheme.SYSTEM -> R.string.theme_system; AppTheme.LIGHT -> R.string.theme_light; AppTheme.DARK -> R.string.theme_dark })
                SegmentedButton(selected = settings.theme == theme, onClick = { onTheme(theme) }, shape = SegmentedButtonDefaults.itemShape(index, 3),
                    modifier = Modifier.fillMaxHeight().heightIn(min = 48.dp).testTag("theme_option_${theme.name}").semantics { contentDescription = description }) {
                    Text(stringResource(when(theme) { AppTheme.SYSTEM -> R.string.theme_system_short; AppTheme.LIGHT -> R.string.theme_light; AppTheme.DARK -> R.string.theme_dark }))
                }
            }
        }
        if (hasError) Text(stringResource(R.string.settings_save_error), color = MaterialTheme.colorScheme.error)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        OutlinedButton(onClick = onData, modifier = Modifier.fillMaxWidth().testTag("manage_data")) { Text(stringResource(R.string.manage_data)) }
        TextButton(onClick = { sheet = "privacy" }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.privacy_policy))
        }
    }
    sheet?.let { mode ->
        val title = stringResource(when (mode) {
            "permissions" -> R.string.rest_permissions
            "tests" -> R.string.rest_tests
            "privacy" -> R.string.privacy_policy
            else -> R.string.rest_help_title
        })
        AlertDialog(onDismissRequest={sheet=null},title={Text(title)},
            text={ Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                when(mode) {
                    "permissions" -> {
                        Text(stringResource(R.string.rest_permissions_help))
                        soundIssue?.let {Text(stringResource(it),Modifier.testTag("rest_sound_issue"))}
                        Text(stringResource(if(exactAllowed)R.string.rest_alert_exact_allowed else R.string.rest_alert_exact_hint))
                        if(!exactAllowed) TextButton(onClick=onExact) { Text(stringResource(R.string.rest_alert_exact_action)) }
                        Text(stringResource(if(notificationsAllowed)R.string.rest_notifications_allowed else R.string.rest_notifications_hint))
                        if(!notificationsAllowed) OutlinedButton(onClick=onNotifications,modifier=Modifier.fillMaxWidth().testTag("allow_background_alerts")) { Text(stringResource(R.string.rest_notifications_action)) }
                        Text(stringResource(if(popupAllowed)R.string.rest_banner_hint else R.string.rest_banner_disabled))
                        OutlinedButton(onClick=onPopup,modifier=Modifier.fillMaxWidth().testTag("configure_rest_popup")) { Text(stringResource(R.string.rest_banner_action)) }
                        if(!batteryUnrestricted) {
                            Text(stringResource(R.string.rest_battery_hint))
                            OutlinedButton(onClick=onBatteryAccess,modifier=Modifier.fillMaxWidth().testTag("rest_battery_access")) { Text(stringResource(R.string.rest_battery_action)) }
                        }
                        if(hyperOs) Text(stringResource(R.string.rest_hyperos_hint))
                    }
                    "tests" -> {
                        Text(stringResource(R.string.rest_tests_help))
                        soundIssue?.let {issue->
                            Text(stringResource(issue))
                            if(issue==R.string.rest_sound_channel_muted || issue==R.string.rest_sound_channel_quiet)OutlinedButton(onClick=onPopup,modifier=Modifier.fillMaxWidth().testTag("configure_rest_sound")) {Text(stringResource(R.string.rest_sound_configure))}
                        }
                        OutlinedButton(onClick=onTestAlert,enabled=!alertBusy,modifier=Modifier.fillMaxWidth().testTag("test_rest_alert")) {Text(stringResource(R.string.test_rest_alert))}
                        alertMessage?.let { Text(stringResource(it)) }
                        OutlinedButton(onClick=onBackgroundTest,enabled=settings.timerSoundEnabled || settings.vibrationEnabled,modifier=Modifier.fillMaxWidth().testTag("test_background_rest")) { Text(stringResource(R.string.rest_background_test)) }
                        Text(stringResource(R.string.rest_background_test_hint))
                        alertStatus?.let { Text(stringResource(R.string.rest_status_label),style=MaterialTheme.typography.titleSmall);Text(it,Modifier.testTag("rest_alert_status")) }
                    }
                    "privacy" -> {
                        Text(stringResource(R.string.privacy_local_data))
                        Text(stringResource(R.string.privacy_file_exports))
                        Text(stringResource(R.string.privacy_retention))
                        Text(stringResource(R.string.privacy_support))
                    }
                    else -> {Text(stringResource(if(settings.restTimerEnabled)R.string.rest_timer_enabled_hint else R.string.rest_timer_disabled_hint));Text(stringResource(R.string.rest_alert_alarm_hint))}
                }
            } },confirmButton={TextButton(onClick={sheet=null}) { Text(stringResource(R.string.close_help)) }})
    }
    if(chooseLanguage) AlertDialog(onDismissRequest={chooseLanguage=false},title={Text(stringResource(R.string.language))},
        text={Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState())) {AppLanguage.entries.forEach { option ->
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).selectable(option==language,role=Role.RadioButton,onClick={chooseLanguage=false;onLanguage(option)}).testTag("language_${option.name}"),verticalAlignment=Alignment.CenterVertically) {
                RadioButton(option==language,onClick=null)
                Spacer(Modifier.width(12.dp))
                Text(if(option==AppLanguage.SYSTEM)stringResource(R.string.language_system)else option.nativeName)
            }
        }}},confirmButton={TextButton(onClick={chooseLanguage=false}){Text(stringResource(R.string.cancel))}})
}

@Composable
private fun SettingsHeading(title:String,onInfo:()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        IconButton(onClick=onInfo) { FichaIcon(R.drawable.ficha_info,stringResource(R.string.information,title)) }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null,
            modifier = Modifier.semantics { contentDescription = label },
            thumbContent = null)
    }
}
