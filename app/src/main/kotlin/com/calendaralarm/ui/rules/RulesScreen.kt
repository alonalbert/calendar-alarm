package com.calendaralarm.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.Center
import androidx.compose.foundation.layout.Arrangement.End
import androidx.compose.foundation.layout.Arrangement.SpaceBetween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow.Companion.Ellipsis
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.ui.theme.AppIcons.MusicNote
import com.calendaralarm.ui.theme.AppIcons.Schedule
import com.calendaralarm.ui.theme.AppIcons.Snooze
import kotlin.time.Duration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    viewModel: RulesViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingRule by remember { mutableStateOf<AlarmRuleEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.loadPreviewEvents()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event Rules") },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRule = null
                    showEditor = true
                    viewModel.loadPreviewEvents()
                },
            ) {
                Icon(Rounded.Add, contentDescription = "Add event rule")
            }
        },
    ) { innerPadding ->
        if (state.rules.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                verticalArrangement = Center,
                horizontalAlignment = CenterHorizontally,
            ) {
                Text(
                    text = "No rules configured",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Tap + to add a title-matching rule. Higher-priority rules at the top win if multiple rules match the same event.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = "Top-most matching rule wins. All-day events and RSVP No events are always ignored.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }

                itemsIndexed(
                    items = state.rules,
                    key = { _, rule -> rule.id },
                ) { index, rule ->
                    RuleCard(
                        rule = rule,
                        settings = state.globalSettings,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.rules.lastIndex,
                        onClick = {
                            editingRule = rule
                            showEditor = true
                            viewModel.loadPreviewEvents()
                        },
                        onToggleEnabled = { enabled -> viewModel.toggleRuleEnabled(rule, enabled) },
                        onMoveUp = { viewModel.moveRuleUp(index) },
                        onMoveDown = { viewModel.moveRuleDown(index) },
                        onDelete = { viewModel.deleteRule(rule) },
                    )
                }
            }
        }
    }

    if (showEditor) {
        val previewEventTitles = remember(state.previewEvents) {
            state.previewEvents.map { it.title }
        }
        RuleEditorSheet(
            initialRule = editingRule,
            globalSettings = state.globalSettings,
            previewEventTitles = previewEventTitles,
            validatePattern = viewModel::validatePattern,
            autocompleteTitles = viewModel::autocompleteTitles,
            matchingPreviewTitles = viewModel::matchingPreviewTitles,
            onDismiss = { showEditor = false },
            onSave = { rule ->
                viewModel.saveRule(rule)
                showEditor = false
            },
        )
    }
}

@Composable
private fun RuleCard(
    rule: AlarmRuleEntity,
    settings: GlobalSettings,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val leadText = rule.leadTime?.let { "${it.inWholeMinutes}m before start" }
        ?: "Default (${settings.defaultLeadTime.inWholeMinutes}m)"
    val rulePreAlarm = rule.preAlarmNotification
    val preAlarm = rulePreAlarm ?: settings.defaultPreAlarmNotification
    val preText = when {
        rulePreAlarm == Duration.ZERO -> "Pre-alarm off"
        rulePreAlarm != null -> "${rulePreAlarm.inWholeMinutes}m pre-notice"
        preAlarm == Duration.ZERO -> "Default (off)"
        else -> "Default (${preAlarm.inWholeMinutes}m)"
    }
    val snoozeText = rule.snoozeDuration?.let { "${it.inWholeMinutes}m snooze" }
        ?: "Default (${settings.snoozeDuration.inWholeMinutes}m)"
    val ringtoneText = rule.ringtoneTitle ?: "Default (${settings.defaultRingtoneTitle})"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (rule.enabled) 1f else 0.6f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = rule.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = rule.matchType.displayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (rule.name.isNotBlank()) {
                        Text(
                            text = "Pattern: ${rule.pattern}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = Ellipsis,
                        )
                    }
                }
                Switch(checked = rule.enabled, onCheckedChange = onToggleEnabled)
            }

            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RuleMetaTag(icon = Schedule, text = leadText)
                RuleMetaTag(icon = Rounded.Notifications, text = preText)
            }
            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RuleMetaTag(icon = Snooze, text = snoozeText)
                RuleMetaTag(icon = MusicNote, text = ringtoneText)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = End,
                verticalAlignment = CenterVertically,
            ) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Rounded.KeyboardArrowUp, contentDescription = "Increase priority")
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Rounded.KeyboardArrowDown, contentDescription = "Decrease priority")
                }
                IconButton(onClick = onDelete) {
                    Icon(Rounded.Delete, contentDescription = "Delete rule")
                }
            }
        }
    }
}

@Composable
private fun RuleMetaTag(
    icon: ImageVector,
    text: String,
) {
    Row(
        verticalAlignment = CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = Ellipsis,
        )
    }
}
