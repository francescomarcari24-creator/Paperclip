package com.project.paperclip.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.resurface.ResurfaceSettings
import com.project.paperclip.ui.components.itemTypeLabel

/** "Riscopri": on/off and how old items are picked for the top of the feed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResurfaceSettingsCard(settings: ResurfaceSettings, onChange: (ResurfaceSettings) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.toggleable(
                    value = settings.enabled,
                    role = Role.Switch,
                    onValueChange = { onChange(settings.copy(enabled = it)) }
                )
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Riscopri", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "Ogni giorno qualche elemento salvato tempo fa torna in cima al feed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(checked = settings.enabled, onCheckedChange = null)
            }

            AnimatedVisibility(visible = settings.enabled) {
                Column {
                    SettingLabel("Elementi al giorno")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ResurfaceSettings.COUNT_OPTIONS.forEachIndexed { index, count ->
                            SegmentedButton(
                                selected = settings.count == count,
                                onClick = { onChange(settings.copy(count = count)) },
                                shape = SegmentedButtonDefaults.itemShape(index, ResurfaceSettings.COUNT_OPTIONS.size)
                            ) { Text("$count") }
                        }
                    }

                    SettingLabel("Salvati da almeno")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ResurfaceSettings.AGE_OPTIONS.forEachIndexed { index, (days, label) ->
                            SegmentedButton(
                                selected = settings.minAgeDays == days,
                                onClick = { onChange(settings.copy(minAgeDays = days)) },
                                shape = SegmentedButtonDefaults.itemShape(index, ResurfaceSettings.AGE_OPTIONS.size)
                            ) { Text(label, maxLines = 1) }
                        }
                    }

                    SettingLabel("Tipi")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ItemType.entries.forEach { type ->
                            val selected = type in settings.types
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val types = if (selected) settings.types - type else settings.types + type
                                    // At least one type, or there would be nothing to pick from
                                    if (types.isNotEmpty()) onChange(settings.copy(types = types))
                                },
                                label = { Text(itemTypeLabel(type)) }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .toggleable(
                                value = settings.includeArchived,
                                role = Role.Switch,
                                onValueChange = { onChange(settings.copy(includeArchived = it)) }
                            )
                    ) {
                        Text(
                            "Anche dall'archivio storico",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = settings.includeArchived, onCheckedChange = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp)
    )
}
