package com.example.wled2dmapper.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.wled2dmapper.model.BackupMeta
import com.example.wled2dmapper.ui.MapperUiState
import com.example.wled2dmapper.ui.theme.AmberContainer
import com.example.wled2dmapper.ui.theme.AmberWarn
import com.example.wled2dmapper.ui.theme.EmeraldContainer
import com.example.wled2dmapper.ui.theme.EmeraldOk
import com.example.wled2dmapper.ui.theme.RoseContainer
import com.example.wled2dmapper.ui.theme.RoseDanger
import com.example.wled2dmapper.ui.theme.SkyAccent
import com.example.wled2dmapper.ui.theme.SlateBorder
import com.example.wled2dmapper.ui.theme.SlateSurface
import com.example.wled2dmapper.ui.theme.SlateSurfaceElevated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupsBottomSheet(
    state: MapperUiState,
    onDismiss: () -> Unit,
    onRefreshDevice: () -> Unit,
    onResetTo1D: () -> Unit,
    onCreateBackup: (String) -> Unit,
    onRevertBackup: (BackupMeta) -> Unit,
    onDeleteBackup: (BackupMeta) -> Unit,
    onToggleRestorePresets: (Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var customLabel by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Backups, Revert & Reset to 1D",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            val dev = state.selectedDevice
            val st = state.wledStatus
            if (dev == null) {
                Surface(
                    color = AmberContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.5f)),
                ) {
                    Text(
                        text = "Select a WLED device on the Devices tab to manage backups, revert settings, or reset to 1D mode.",
                        modifier = Modifier.padding(12.dp),
                        color = AmberWarn,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                // Device live summary
                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${st?.name ?: dev.name} (${dev.host})",
                                fontWeight = FontWeight.Bold,
                            )
                            val modeStr = if (st?.is2d == true && st.matrix != null) {
                                "2D Matrix ${st.matrix.w}×${st.matrix.h}"
                            } else {
                                "1D Strip"
                            }
                            val mapsStr = st?.existingLedMaps?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "None"
                            Text(
                                text = "Mode: $modeStr · LEDs: ${st?.ledCount ?: dev.ledCount ?: "?"} · Maps: $mapsStr",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onRefreshDevice, enabled = !state.isBackupBusy) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh WLED status")
                        }
                    }
                }

                // Live status box
                if (state.backupStatusText.isNotBlank() || state.isBackupBusy) {
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SkyAccent.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (state.isBackupBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                text = state.backupStatusText.ifBlank { "Working…" },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                // Unstick / Reset to 1D Card
                Surface(
                    color = RoseContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = RoseDanger, modifier = Modifier.size(18.dp))
                            Text("Unstick Device for Re-Scanning", fontWeight = FontWeight.Bold, color = RoseDanger)
                        }
                        Text(
                            text = "Deletes all ledmap*.json files via DELETE /edit, switches WLED to 1D Strip (SOMP=0), reboots, and unfreezes Segment 0 so every physical LED lights again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Button(
                            onClick = onResetTo1D,
                            enabled = !state.isBackupBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear LED Map & Reset to 1D")
                        }
                    }
                }

                // Create Manual Backup
                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Create Full Backup Now", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Snapshots cfg, presets.json, live state, and ledmap*.json locally on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = customLabel,
                                onValueChange = { customLabel = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("Optional label (e.g. Tree v1)") },
                            )
                            FilledTonalButton(
                                onClick = {
                                    onCreateBackup(customLabel)
                                    customLabel = ""
                                },
                                enabled = !state.isBackupBusy,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            ) {
                                Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Backup")
                            }
                        }
                    }
                }

                // Saved Backups List
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Saved Backups (${state.backups.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Safe revert restores ledmaps, 1D/2D matrix settings, non-network cfg, and state. Wi-Fi credentials (nw/ap/wifi) are NEVER touched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldOk,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = state.restorePresetsOnRevert,
                            onCheckedChange = onToggleRestorePresets,
                        )
                        Text("Also restore presets.json on revert", style = MaterialTheme.typography.bodySmall)
                    }

                    if (state.backups.isEmpty()) {
                        Text(
                            text = "No backups saved yet. An Original Pre-Map backup is auto-saved before your first scan or deploy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        for (b in state.backups) {
                            val mode = if (b.is2d && b.matrix != null) "2D (${b.matrix.w}×${b.matrix.h})" else "1D Strip"
                            val maps = if (b.ledmapFiles.isNotEmpty()) "maps: ${b.ledmapFiles.joinToString(", ")}" else "no ledmap"
                            Surface(
                                color = SlateSurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (b.isOriginal) EmeraldOk.copy(alpha = 0.6f) else SlateBorder),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(b.label, fontWeight = FontWeight.SemiBold)
                                            if (b.isOriginal) {
                                                StatusPill("ORIGINAL", EmeraldOk, EmeraldContainer)
                                            }
                                        }
                                        Text(
                                            text = "$mode · ${b.ledCount ?: "?"} LEDs · $maps",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = b.createdAt.take(19).replace('T', ' '),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Button(
                                        onClick = { onRevertBackup(b) },
                                        enabled = !state.isBackupBusy,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Revert")
                                    }
                                    IconButton(
                                        onClick = { onDeleteBackup(b) },
                                        enabled = !state.isBackupBusy,
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete backup")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RawJsonInspectorDialog(
    summary: String,
    prettyJson: String,
    minifiedJson: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = { Text("Inspect ledmap.json", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = SkyAccent,
                )
                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    Text(
                        text = prettyJson.take(16_000) + if (prettyJson.length > 16_000) "\n… (truncated in preview; Copy/Share exports full JSON)" else "",
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("ledmap.json", minifiedJson))
                    onCopied()
                },
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Minified")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
