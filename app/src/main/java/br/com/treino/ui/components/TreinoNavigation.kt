package br.com.treino.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.ui.theme.RapidGraphite

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TreinoPageTopBar(title: String) {
    val isHome = title == stringResource(R.string.home)
    TopAppBar(
        title = {
            if (isHome) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(38.dp).background(RapidGraphite, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(painterResource(R.drawable.rapid_gym_symbol), null, Modifier.size(32.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Image(
                            painterResource(R.drawable.rapid_gym_wordmark),
                            stringResource(R.string.app_name),
                            Modifier.width(132.dp).heightIn(max = 26.dp),
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onBackground),
                        )
                        Text(
                            stringResource(R.string.brand_tagline),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(title, style = MaterialTheme.typography.headlineMedium)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun TreinoNavigationBar(selectedRoute: String, onNavigate: (String) -> Unit) {
    data class Item(val route: String, val label: Int, val icon: Int, val activeIcon: Int)
    val items = listOf(Item("home", R.string.home, R.drawable.ficha_home, R.drawable.ficha_home_filled),
        Item("programs", R.string.programs, R.drawable.ficha_list_alt, R.drawable.ficha_list_alt_filled),
        Item("exercises", R.string.exercises, R.drawable.ficha_fitness_center, R.drawable.ficha_fitness_center_filled),
        Item("history", R.string.history, R.drawable.ficha_history, R.drawable.ficha_history_filled),
        Item("settings", R.string.settings, R.drawable.ficha_settings, R.drawable.ficha_settings_filled))
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                items.forEach { item ->
                    val selected = item.route == selectedRoute
                    Column(Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = { onNavigate(item.route) })
                        .heightIn(min = 72.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(56.dp, 32.dp).background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                            RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                            FichaIcon(if (selected) item.activeIcon else item.icon, null,
                                tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(item.label), Modifier.fillMaxWidth(), maxLines = 2, textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
