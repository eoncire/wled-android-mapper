package com.example.wled2dmapper.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.wled2dmapper.model.ScanSession
import com.example.wled2dmapper.model.WledDevice
import com.example.wled2dmapper.ui.MapperUiState
import com.example.wled2dmapper.ui.theme.EmeraldContainer
import com.example.wled2dmapper.ui.theme.EmeraldOk
import com.example.wled2dmapper.ui.theme.SkyAccent
import com.example.wled2dmapper.ui.theme.SlateBorder
import com.example.wled2dmapper.ui.theme.SlateSurface
import com.example.wled2dmapper.ui.theme.SlateSurfaceElevated

@Composable
fun DevicesScreen(
    state: MapperUiState,
    onAddManualDevice: (String) -> Unit,
    onSelectDevice: (WledDevice, Boolean) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onDiscover: (Boolean) -> Unit,
    onOpenBackups: () -> Unit,
    onLoadScan: (ScanSession) -> Unit,
    onDeleteScan: (String) -> Unit,
) {
    var manualHost by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Add Manual IP / Hostname
        item {
            SectionCard(
                title = "Add WLED Controller",
                subtitle = "Enter a local IP or mDNS hostname (e.g. 192.168.1.50 or wled-tree.local)",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = manualHost,
                        onValueChange = { manualHost = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("192.168.1.50") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (manualHost.isNotBlank() && !state.isAddingDevice) {
                                    onAddManualDevice(manualHost)
                                    manualHost = ""
                                }
                            },
                        ),
                    )
                    Button(
                        onClick = {
                            if (manualHost.isNotBlank()) {
                                onAddManualDevice(manualHost)
                                manualHost = ""
                            }
                        },
                        enabled = manualHost.isNotBlank() && !state.isAddingDevice,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        if (state.isAddingDevice) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                }
            }
        }

        // 2. Working List
        item {
            SectionCard(
                title = "Working List (${state.workingDevices.size})",
                subtitle = "Persisted locally on your phone",
            ) {
                if (state.workingDevices.isEmpty()) {
                    Text(
                        text = "No WLED devices saved yet. Run network discovery below or enter an IP above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (dev in state.workingDevices) {
                            val isSelected = state.selectedDevice?.let {
                                it.id == dev.id || it.host == dev.host
                            } == true
                            WorkingDeviceRow(
                                device = dev,
                                isSelected = isSelected,
                                onSelectAndScan = { onSelectDevice(dev, true) },
                                onBackups = {
                                    onSelectDevice(dev, false)
                                    onOpenBackups()
                                },
                                onRemove = { onRemoveDevice(dev.id) },
                            )
                        }
                    }
                }
            }
        }

        // 3. Auto-Discovery (NsdManager + /24 Subnet Sweep)
        item {
            SectionCard(
                title = "Network Discovery",
                subtitle = "mDNS (_wled._tcp) with /24 LAN subnet sweep fallback",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onDiscover(false) },
                        enabled = !state.isDiscovering,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("mDNS Scan", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = { onDiscover(true) },
                        enabled = !state.isDiscovering,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("/24 Sweep", maxLines = 1)
                    }
                }

                if (state.isDiscovering || state.discoveryStatus.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.isDiscovering) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        Text(
                            text = state.discoveryStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                if (state.discoveredDevices.isEmpty()) {
                    Text(
                        text = "Tap mDNS Scan or /24 Sweep to find WLED controllers on your Wi-Fi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val workingKeys = state.workingDevices.flatMap { listOfNotNull(it.mac, it.ip, it.host) }.toSet()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (dev in state.discoveredDevices) {
                            val added = (dev.mac != null && dev.mac in workingKeys) || dev.ip in workingKeys
                            Surface(
                                color = SlateSurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SlateBorder),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Default.Router, contentDescription = null, modifier = Modifier.size(16.dp), tint = SkyAccent)
                                            Text(dev.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (!dev.source.isNullOrBlank()) {
                                                StatusPill(text = dev.source.uppercase(), color = EmeraldOk, bg = EmeraldContainer)
                                            }
                                        }
                                        Text(
                                            text = "${dev.ip} · ${dev.ledCount ?: "?"} LEDs${dev.ver?.let { " · v$it" } ?: ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (added) {
                                        OutlinedButton(
                                            onClick = { onAddManualDevice(dev.host) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Added")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onAddManualDevice(dev.host) },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("Add")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Saved Scan Sessions
        item {
            SectionCard(
                title = "Saved Scan Sessions (${state.savedScans.size})",
                subtitle = "Reload past scans to adjust grid size, inspect unfound LEDs, or redeploy",
            ) {
                if (state.savedScans.isEmpty()) {
                    Text(
                        text = "No saved scans yet. Finish a scan and tap Save Session on the Review tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (scan in state.savedScans) {
                            val foundCnt = scan.results.count { it.found }
                            val totalCnt = scan.results.size
                            Surface(
                                color = SlateSurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SlateBorder),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(scan.mapName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${scan.meta.host} · $foundCnt/$totalCnt visible · ${scan.gridConfig.width}×${scan.gridConfig.height}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = scan.savedAt.take(19).replace('T', ' '),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { onLoadScan(scan) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Load")
                                    }
                                    IconButton(onClick = { onDeleteScan(scan.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete scan")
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
private fun WorkingDeviceRow(
    device: WledDevice,
    isSelected: Boolean,
    onSelectAndScan: () -> Unit,
    onBackups: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        color = SlateSurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) SkyAccent else SlateBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isSelected) {
                            StatusPill(text = "ACTIVE", color = EmeraldOk, bg = EmeraldContainer)
                        }
                    }
                    Text(
                        text = "${device.ip} · ${device.ledCount?.let { "$it LEDs" } ?: "? LEDs"}${device.ver?.let { " · v$it" } ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onBackups) {
                    Icon(Icons.Default.Shield, contentDescription = "Backups & Revert", tint = SkyAccent)
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove device")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onSelectAndScan,
                modifier = Modifier.fillMaxWidth(),
                colors = if (isSelected) {
                    ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = MaterialTheme.colorScheme.onSecondary)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isSelected) "Open Camera Scanner" else "Select & Open Scanner")
            }
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    headerAction: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, SlateBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                headerAction?.invoke()
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}
