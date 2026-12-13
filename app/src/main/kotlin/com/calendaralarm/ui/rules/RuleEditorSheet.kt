package com.calendaralarm.ui.rules

import android.app.Activity.RESULT_OK
import android.content.Intent
import android.media.RingtoneManager
import android.media.RingtoneManager.ACTION_RINGTONE_PICKER
import android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI
import android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
import android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT
import android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT
import android.media.RingtoneManager.EXTRA_RINGTONE_TITLE
import android.media.RingtoneManager.EXTRA_RINGTONE_TYPE
import android.media.RingtoneManager.TYPE_ALARM
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.End
import androidx.compose.foundation.layout.Arrangement.SpaceBetween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType.Companion.Number
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow.Companion.Ellipsis
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.MatchType
import com.calendaralarm.data.db.MatchType.CONTAINS
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.ui.theme.AppIcons.MusicNote
import kotlin.time.Duration

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditorSheet(
    initialRule: AlarmRuleEntity?,
    globalSettings: GlobalSettings,
    previewEventTitles: List<String>,
    validatePattern: (String, MatchType) -> String?,
    autocompleteTitles: (String, MatchType, Boolean) -> List<String>,
    matchingPreviewTitles: (String, MatchType, Boolean) -> List<String>,
    onDismiss: () -> Unit,
    onSave: (AlarmRuleEntity) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember(initialRule) { mutableStateOf(initialRule?.name.orEmpty()) }
    var patternField by remember(initialRule) {
        val initial = initialRule?.pattern.orEmpty()
        mutableStateOf(TextFieldValue(text = initial, selection = TextRange(initial.length)))
    }
    val pattern = patternField.text
    var autocompleteExpanded by remember(initialRule) { mutableStateOf(false) }
    var matchType by remember(initialRule) { mutableStateOf(initialRule?.matchType ?: CONTAINS) }
    var caseSensitive by remember(initialRule) { mutableStateOf(initialRule?.caseSensitive ?: false) }

    var overrideLeadTime by remember(initialRule) { mutableStateOf(initialRule?.leadTime != null) }
    var leadTimeInput by remember(initialRule) {
        mutableStateOf((initialRule?.leadTime ?: globalSettings.defaultLeadTime).inWholeMinutes.toString())
    }

    var overridePreAlarm by remember(initialRule) { mutableStateOf(initialRule?.preAlarmNotification != null) }
    var preAlarmInput by remember(initialRule) {
        mutableStateOf(
            (initialRule?.preAlarmNotification ?: globalSettings.defaultPreAlarmNotification).inWholeMinutes.toString(),
        )
    }

    var overrideSnooze by remember(initialRule) { mutableStateOf(initialRule?.snoozeDuration != null) }
    var snoozeInput by remember(initialRule) {
        mutableStateOf(
            (initialRule?.snoozeDuration ?: globalSettings.snoozeDuration).inWholeMinutes.toString(),
        )
    }

    var ringtoneUri by remember(initialRule) { mutableStateOf(initialRule?.ringtoneUri) }
    var ringtoneTitle by remember(initialRule) { mutableStateOf(initialRule?.ringtoneTitle) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val pickedUri: Uri? = if (SDK_INT >= TIRAMISU) {
                result.data?.getParcelableExtra(EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(EXTRA_RINGTONE_PICKED_URI)
            }
            if (pickedUri != null) {
                ringtoneUri = pickedUri.toString()
                ringtoneTitle = RingtoneManager.getRingtone(context, pickedUri)?.getTitle(context)
                    ?: "Custom ringtone"
            } else {
                ringtoneUri = null
                ringtoneTitle = null
            }
        }
    }

    val patternError = remember(pattern, matchType) {
        if (pattern.isEmpty()) null else validatePattern(pattern, matchType)
    }
    val autocompleteSuggestions = remember(pattern, matchType, caseSensitive, previewEventTitles) {
        if (pattern.isNotBlank()) {
            autocompleteTitles(pattern, matchType, caseSensitive)
        } else {
            emptyList()
        }
    }
    val showAutocomplete = autocompleteExpanded && autocompleteSuggestions.isNotEmpty()
    val previewMatches = remember(pattern, matchType, caseSensitive, previewEventTitles) {
        if (patternError == null && pattern.isNotBlank()) {
            matchingPreviewTitles(pattern, matchType, caseSensitive)
        } else {
            emptyList()
        }
    }

    val canSave = pattern.isNotBlank() && patternError == null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (initialRule == null) "New Event Rule" else "Edit Event Rule",
                style = MaterialTheme.typography.titleLarge,
            )

            ExposedDropdownMenuBox(
                expanded = showAutocomplete,
                onExpandedChange = { expanded ->
                    autocompleteExpanded = expanded && pattern.isNotBlank() && autocompleteSuggestions.isNotEmpty()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = patternField,
                    onValueChange = { newValue ->
                        val textChanged = newValue.text != patternField.text
                        patternField = newValue
                        if (textChanged) {
                            autocompleteExpanded = newValue.text.isNotBlank()
                        }
                    },
                    label = { Text("Event title pattern *") },
                    placeholder = { Text("e.g., Standup or ^Flight.*") },
                    isError = patternError != null,
                    supportingText = patternError?.let { err -> { Text(err) } },
                    singleLine = true,
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryEditable)
                        .fillMaxWidth(),
                )

                ExposedDropdownMenu(
                    expanded = showAutocomplete,
                    onDismissRequest = { autocompleteExpanded = false },
                ) {
                    autocompleteSuggestions.forEach { title ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = title,
                                    maxLines = 1,
                                    overflow = Ellipsis,
                                )
                            },
                            onClick = {
                                patternField = TextFieldValue(
                                    text = title,
                                    selection = TextRange(title.length),
                                )
                                autocompleteExpanded = false
                            },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Rule label (optional)") },
                placeholder = { Text("Defaults to pattern") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Match mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MatchType.entries.forEach { type ->
                    FilterChip(
                        selected = matchType == type,
                        onClick = { matchType = type },
                        label = { Text(type.displayLabel) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Text("Case sensitive", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
            }

            if (previewMatches.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Matches upcoming events:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        previewMatches.forEach { title ->
                            Text(
                                text = "• $title",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // Lead time override
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Custom alarm lead time", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Global default: ${globalSettings.defaultLeadTime.inWholeMinutes} min before start",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = overrideLeadTime, onCheckedChange = { overrideLeadTime = it })
            }

            if (overrideLeadTime) {
                OutlinedTextField(
                    value = leadTimeInput,
                    onValueChange = { input -> leadTimeInput = input.filter { it.isDigit() } },
                    label = { Text("Minutes before event start") },
                    keyboardOptions = KeyboardOptions(keyboardType = Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Pre-alarm notification override
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Custom pre-alarm notice", style = MaterialTheme.typography.bodyLarge)
                    val globalPreText = if (globalSettings.defaultPreAlarmNotification == Duration.ZERO) {
                        "Off"
                    } else {
                        "${globalSettings.defaultPreAlarmNotification.inWholeMinutes} min before alarm"
                    }
                    Text(
                        text = "Global default: $globalPreText",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = overridePreAlarm, onCheckedChange = { overridePreAlarm = it })
            }

            if (overridePreAlarm) {
                OutlinedTextField(
                    value = preAlarmInput,
                    onValueChange = { input -> preAlarmInput = input.filter { it.isDigit() } },
                    label = { Text("Minutes before alarm (0 = disable)") },
                    keyboardOptions = KeyboardOptions(keyboardType = Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Snooze duration override
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Custom snooze length", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Global default: ${globalSettings.snoozeDuration.inWholeMinutes} min",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = overrideSnooze, onCheckedChange = { overrideSnooze = it })
            }

            if (overrideSnooze) {
                OutlinedTextField(
                    value = snoozeInput,
                    onValueChange = { input -> snoozeInput = input.filter { it.isDigit() } },
                    label = { Text("Snooze duration in minutes (1–60)") },
                    keyboardOptions = KeyboardOptions(keyboardType = Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider()

            // Ringtone override
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Alarm ringtone", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = ringtoneTitle ?: "Default (${globalSettings.defaultRingtoneTitle})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ringtoneUri != null) {
                        TextButton(
                            onClick = {
                                ringtoneUri = null
                                ringtoneTitle = null
                            },
                        ) {
                            Text("Default")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val pickerIntent = Intent(ACTION_RINGTONE_PICKER).apply {
                                putExtra(EXTRA_RINGTONE_TYPE, TYPE_ALARM)
                                putExtra(EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(EXTRA_RINGTONE_SHOW_SILENT, false)
                                putExtra(EXTRA_RINGTONE_TITLE, "Select Alarm Ringtone")
                              val current = ringtoneUri?.toUri()
                                    ?: RingtoneManager.getDefaultUri(TYPE_ALARM)
                                putExtra(EXTRA_RINGTONE_EXISTING_URI, current)
                            }
                            ringtonePickerLauncher.launch(pickerIntent)
                        },
                    ) {
                        Icon(MusicNote, contentDescription = null)
                        Spacer(modifier = Modifier.padding(2.dp))
                        Text("Pick")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = End,
                verticalAlignment = CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.padding(4.dp))
                Button(
                    enabled = canSave,
                    onClick = {
                        val parsedLead = if (overrideLeadTime) {
                            leadTimeInput.toIntOrNull()?.coerceIn(0, 1440)
                        } else {
                            null
                        }
                        val parsedPre = if (overridePreAlarm) {
                            preAlarmInput.toIntOrNull()?.coerceIn(0, 1440)
                        } else {
                            null
                        }
                        val parsedSnooze = if (overrideSnooze) {
                            snoozeInput.toIntOrNull()?.coerceIn(1, 60)
                        } else {
                            null
                        }
                        val result = (initialRule ?: AlarmRuleEntity(pattern = pattern.trim())).copy(
                            name = name.trim(),
                            pattern = pattern.trim(),
                            matchType = matchType,
                            caseSensitive = caseSensitive,
                            leadTimeMinutes = parsedLead,
                            preAlarmNotificationMinutes = parsedPre,
                            snoozeDurationMinutes = parsedSnooze,
                            ringtoneUri = ringtoneUri,
                            ringtoneTitle = ringtoneTitle,
                        )
                        onSave(result)
                    },
                ) {
                    Text("Save Rule")
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
