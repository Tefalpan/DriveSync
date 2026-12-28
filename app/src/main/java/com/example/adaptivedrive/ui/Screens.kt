package com.example.adaptivedrive.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Divider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.adaptivedrive.AdaptiveUiState
import com.example.adaptivedrive.SimulatorState
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.StemSlot

@Composable
fun MainScreen(vm: MainViewModel, onRequestPermissions: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    AdaptiveDriveTheme(
        accentPrimary = Color(ui.genre.accentPrimary.toInt()),
        accentSecondary = Color(ui.genre.accentSecondary.toInt())
    ) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val sim by vm.sim.collectAsStateWithLifecycle()
        val tabs = listOf("Drive", "Simulator", "Settings")

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(
                    containerColor = ModuleSurface,
                    tonalElevation = 0.dp,
                    windowInsets = NavigationBarDefaults.windowInsets
                ) {
                    tabs.forEachIndexed { i, label ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = {},
                            label = {
                                Text(
                                    label.uppercase(), letterSpacing = 1.sp,
                                    fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = Cream.copy(alpha = 0.5f),
                                unselectedTextColor = Cream.copy(alpha = 0.5f)
                            )
                        )
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    0 -> DriveScreen(ui, vm, onRequestPermissions)
                    1 -> SimulatorScreen(ui, sim, vm)
                    else -> SettingsScreen(ui, vm)
                }
            }
        }
    }
}

@Composable
private fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

private val dim @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = OnAccent,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    uncheckedBorderColor = OutlineBright
)

// ---------------------------------------------------------------------- DRIVE

@Composable
private fun DriveScreen(ui: AdaptiveUiState, vm: MainViewModel, onRequestPermissions: () -> Unit) {
    Page {
        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(ui.genre.label)
                Text(ui.key.label, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        ui.simulatorActive -> "SOURCE: SIMULATOR"
                        ui.sensorOnly -> "NO GPS - MOTION SENSORS ONLY"
                        ui.gpsLocked -> "GPS LOCKED"
                        else -> "WAITING FOR GPS…"
                    },
                    fontSize = 11.sp, letterSpacing = 0.8.sp, color = dim, fontFamily = MonoFont
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            ReadoutModule("Speed", "${ui.speedKmh.toInt()}", Modifier.weight(1f))
            ReadoutModule("BPM", "${ui.bpm.toInt()}" + if (ui.bpmLockEnabled) " \u25A0" else "", Modifier.weight(1f), accented = ui.bpmLockEnabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            ReadoutModule("State", ui.drivingState.label, Modifier.weight(1f))
            ReadoutModule("Arc", ui.section.label, Modifier.weight(1f))
        }

        if (!ui.locationGranted && !ui.simulatorActive) {
            Module(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Location permission is off. Music will adapt to motion only.")
                    OutlineButton("Grant location", onRequestPermissions)
                }
            }
        }
        ui.note?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            AccentButton(if (ui.isPlaying) "Pause" else "Play", vm::togglePlay, Modifier.weight(1f))
            OutlineButton("Change key", vm::nextVibe, Modifier.weight(1f))
        }
        Module(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto key changes", fontWeight = FontWeight.Medium)
                    Text("~2-3 min at a steady speed · off = locked", fontSize = 11.sp, color = dim)
                }
                Switch(checked = ui.autoAdapt, onCheckedChange = { vm.toggleAutoAdapt() }, colors = switchColors())
            }
        }

        SectionLabel("Stem mixer")
        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StemSlot.values().forEach { slot ->
                    val level = (ui.levels[slot] ?: 0f).coerceIn(0f, 1f)
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(slot.label, fontSize = 13.sp)
                            Text("${(level * 100).toInt()}%", color = dim, fontFamily = MonoFont, fontSize = 13.sp)
                        }
                        LinearProgressIndicator(
                            progress = { level }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = OutlineDim
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------- SIMULATOR

@Composable
private fun SimulatorScreen(ui: AdaptiveUiState, sim: SimulatorState, vm: MainViewModel) {
    Page {
        Text("Drive simulator", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "Enable the simulator, press Play, then use presets or sliders. Drag Speed to feel the " +
                "layers fade in and out; Corner triggers the filter sweep.",
            color = dim, fontSize = 13.sp
        )
        Module(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Use simulator instead of sensors", Modifier.weight(1f))
                Switch(checked = sim.enabled, onCheckedChange = { v -> vm.updateSim { it.copy(enabled = v) } }, colors = switchColors())
            }
        }
        AccentButton(if (ui.isPlaying) "Pause" else "Play", vm::togglePlay, Modifier.fillMaxWidth())

        SectionLabel("${ui.vehicleMode.label} speed presets")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ui.vehicleMode.anchorsKmh.forEach { kmh ->
                Chip(
                    if (kmh == 0f) "0" else kmh.toInt().toString(),
                    selected = false,
                    onClick = { vm.updateSim { it.copy(enabled = true, trafficPattern = false, speedKmh = kmh) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlineButton("Traffic", { vm.updateSim { it.copy(enabled = true, trafficPattern = true) } }, Modifier.weight(1f))
            OutlineButton("Spirited", { vm.updateSim { it.copy(enabled = true, trafficPattern = false, speedKmh = 115f, longG = 0.15f, latG = 0.35f) } }, Modifier.weight(1f))
        }
        OutlineButton("Corner (filter sweep only)", vm::simulateTurn, Modifier.fillMaxWidth())

        LabeledSlider("Speed", "${sim.speedKmh.toInt()} km/h", sim.speedKmh, 0f..200f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(speedKmh = v) }
        }
        LabeledSlider("Accelerate (+) / brake (−)", "%.2f g".format(sim.longG), sim.longG, -0.6f..0.6f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(longG = v) }
        }
        LabeledSlider("Cornering", "%.2f g".format(sim.latG), sim.latG, 0f..0.8f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(latG = v) }
        }
        if (sim.trafficPattern) Text("Traffic pattern is driving speed and acceleration automatically.", fontSize = 12.sp, color = dim)

        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel("Now")
                Text(
                    "${ui.drivingState.label} · ${ui.key.label} · ${ui.bpm.toInt()} BPM · ${ui.section.label}\n" +
                        "intensity ${(ui.intensity * 100).toInt()}% · steady ${ui.steadySecs}s",
                    fontFamily = MonoFont, fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 13.sp)
            Text(value, fontFamily = MonoFont, fontSize = 13.sp)
        }
        Slider(value = v, onValueChange = onChange, valueRange = range, enabled = enabled, colors = flatSliderColors())
    }
}

// -------------------------------------------------------------------- SETTINGS

@Composable
private fun SettingsScreen(ui: AdaptiveUiState, vm: MainViewModel) {
    Page {
        Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        SectionLabel("Vehicle")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            ui.availableVehicleModes.forEach { mode ->
                val active = ui.vehicleMode.id == mode.id
                Module(Modifier.weight(1f), selected = active, onClick = { vm.selectVehicleMode(mode) }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(mode.label, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("0-${mode.topSpeedKmh.toInt()} km/h", fontSize = 11.sp, color = dim, fontFamily = MonoFont)
                    }
                }
            }
        }

        SectionLabel("Genre")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ui.availableGenres.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { profile ->
                        val active = ui.genre.id == profile.id
                        Module(Modifier.weight(1f), selected = active, onClick = { vm.selectGenre(profile) }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(profile.label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("${profile.baseBpm.toInt()} BPM", fontSize = 11.sp, color = dim, fontFamily = MonoFont)
                            }
                        }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }

        var showCreateDialog by remember { mutableStateOf(false) }
        OutlineButton("+ New genre", { showCreateDialog = true }, Modifier.fillMaxWidth())
        if (showCreateDialog) {
            CreateGenreDialog(
                onDismiss = { showCreateDialog = false },
                onCreate = { name, bpm -> vm.createCustomGenre(name, bpm); showCreateDialog = false }
            )
        }
        if (ui.isCustomGenre) {
            OutlineButton("Delete ${ui.genre.label}", { vm.deleteCustomGenre(ui.genre.id) }, Modifier.fillMaxWidth())
        }

        Divider(Modifier.padding(vertical = 2.dp), color = OutlineDim)

        SectionLabel("Tempo")
        Module(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Lock BPM", fontWeight = FontWeight.Medium)
                    Text("Varispeed shifts pitch a little; lock for a fixed tone", fontSize = 11.sp, color = dim)
                }
                Switch(
                    checked = ui.bpmLockEnabled,
                    onCheckedChange = { on -> vm.setBpmLock(on, ui.bpmLockValue) },
                    colors = switchColors()
                )
            }
        }
        var lockSlider by remember(ui.genre.id) { mutableFloatStateOf(ui.bpmLockValue) }
        LabeledSlider(
            "Locked tempo", "${lockSlider.toInt()} BPM", lockSlider,
            ui.genre.minBpm..ui.genre.maxBpm, ui.bpmLockEnabled
        ) { v ->
            lockSlider = v
            vm.setBpmLock(true, v)
        }

        Divider(Modifier.padding(vertical = 2.dp), color = OutlineDim)

        var section by rememberSaveable { mutableIntStateOf(0) }
        SegmentedControl(listOf("Keys", "Pro settings", "Sounds"), section, { section = it }, Modifier.fillMaxWidth())
        when (section) {
            0 -> KeysSection(ui, vm)
            1 -> ProSettingsSection(ui, vm)
            else -> SoundsSection(ui, vm)
        }
    }
}

@Composable
private fun CreateGenreDialog(onDismiss: () -> Unit, onCreate: (String, Float) -> Unit) {
    var name by remember { mutableStateOf("") }
    var bpmText by remember { mutableStateOf("120") }
    Dialog(onDismissRequest = onDismiss) {
        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("New genre", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Name it and set its tempo. You'll then import stems for it in Sounds - the app " +
                        "works out the exact length to render in Maschine.",
                    fontSize = 12.sp, color = dim
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text("Name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), colors = flatTextFieldColors()
                )
                OutlinedTextField(
                    value = bpmText, onValueChange = { bpmText = it.filter { c -> c.isDigit() } },
                    label = { Text("BPM") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    colors = flatTextFieldColors()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlineButton("Cancel", onDismiss, Modifier.weight(1f))
                    AccentButton(
                        "Create", {
                            val bpm = bpmText.toFloatOrNull() ?: 120f
                            onCreate(name, bpm)
                        },
                        Modifier.weight(1f), enabled = name.isNotBlank() && (bpmText.toFloatOrNull() ?: 0f) > 0f
                    )
                }
            }
        }
    }
}

@Composable
private fun flatTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = ModuleSurfaceRaised, unfocusedContainerColor = ModuleSurface,
    focusedIndicatorColor = MaterialTheme.colorScheme.primary, unfocusedIndicatorColor = OutlineDim,
    focusedTextColor = Cream, unfocusedTextColor = Cream,
    focusedLabelColor = MaterialTheme.colorScheme.primary, unfocusedLabelColor = dim,
    cursorColor = MaterialTheme.colorScheme.primary
)

@Composable
private fun KeysSection(ui: AdaptiveUiState, vm: MainViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(ui.genre.blurb, color = dim, fontSize = 13.sp)
        MusicKey.values().forEach { key ->
            val active = ui.key == key
            Module(Modifier.fillMaxWidth(), selected = active, onClick = { vm.jumpToKey(key) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(key.label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        if (active) Text("NOW", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontFamily = MonoFont)
                    }
                    Text("Modulates to: " + key.neighbors.joinToString(", ") { it.label }, fontSize = 12.sp, color = dim)
                }
            }
        }
    }
}

@Composable
private fun ProSettingsSection(ui: AdaptiveUiState, vm: MainViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "What plays at each speed, for ${ui.genre.label} on ${ui.vehicleMode.label.lowercase()} mode - " +
                "including standing still (0). Pick a speed, drag each layer, then tap Save.",
            fontSize = 12.sp, color = dim
        )
        var speedIdx by remember(ui.genre.id, ui.vehicleMode.id) { mutableIntStateOf(0) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            items(ui.vehicleMode.anchorsKmh.size) { i ->
                val kmh = ui.vehicleMode.anchorsKmh[i]
                Chip(if (kmh == 0f) "0" else kmh.toInt().toString(), selected = speedIdx == i, onClick = { speedIdx = i })
            }
        }
        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StemSlot.values().forEach { slot ->
                    ProLayerSlider(vm, slot, ui.genre.id, ui.vehicleMode.id, speedIdx)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            AccentButton("Save", vm::saveLayerEdits, Modifier.weight(1f), enabled = ui.hasUnsavedLayerEdits)
            if (ui.layersCustomised) {
                OutlineButton("Reset to default", vm::resetLayers, Modifier.weight(1f))
            }
        }
        if (ui.hasUnsavedLayerEdits) {
            Text("Unsaved buildup changes for ${ui.genre.label}.", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun SoundsSection(ui: AdaptiveUiState, vm: MainViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (ui.isCustomGenre)
                "Import every layer for a key before it becomes playable. A tick below means that key is complete."
            else
                "Replace any layer with your own file; revert to bring back the bundled default.",
            fontSize = 12.sp, color = dim
        )
        var selectedKey by remember(ui.genre.id) { mutableStateOf<MusicKey?>(MusicKey.A_MINOR) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            MusicKey.values().forEach { key ->
                val ready = key in ui.readyKeys
                Chip(
                    key.label.substringBefore(" ") + (if (ready) " \u2713" else ""),
                    selected = selectedKey == key, onClick = { selectedKey = key }, modifier = Modifier.weight(1f)
                )
            }
        }
        Chip("Drums", selected = selectedKey == null, onClick = { selectedKey = null }, modifier = Modifier.width(90.dp))

        val slots = StemSlot.values().filter { it.keyed == (selectedKey != null) }
        Module(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                slots.forEach { slot ->
                    Text(slot.label, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    for (v in 0 until slot.variants) {
                        SoundRow(vm, selectedKey, slot, v, ui.genre.label, ui.isCustomGenre)
                    }
                }
            }
        }
        ui.note?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
    }
}

@Composable
private fun SoundRow(vm: MainViewModel, key: MusicKey?, slot: StemSlot, variant: Int, genreLabel: String, isCustomGenre: Boolean) {
    var overridden by remember(key, slot, variant) { mutableStateOf(vm.hasOverride(key, slot, variant)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importStem(uri, key, slot, variant)
            overridden = true
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Variant ${variant + 1}", fontSize = 13.sp)
            Text(
                when {
                    overridden -> "Custom file"
                    isCustomGenre -> "Missing - not playable yet"
                    else -> "Default ($genreLabel)"
                },
                fontSize = 11.sp, color = dim
            )
        }
        OutlineButton("Import", { launcher.launch(arrayOf("audio/*")) }, Modifier.width(90.dp))
        if (overridden) {
            OutlineButton("Revert", { vm.revertStem(key, slot, variant); overridden = false }, Modifier.width(90.dp))
        }
    }
}

@Composable
private fun ProLayerSlider(vm: MainViewModel, slot: StemSlot, genreId: String, modeId: String, speedIdx: Int) {
    // Re-seeds from the saved value whenever the genre, vehicle mode, or the selected speed changes;
    // keeps the user's in-progress drag otherwise (vm.layerAnchors() is a snapshot, not an observed flow).
    var value by remember(genreId, modeId, speedIdx, slot) { mutableFloatStateOf(vm.layerAnchors(slot)[speedIdx]) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(slot.label, fontSize = 13.sp)
            Text("${(value * 100).toInt()}%", color = dim, fontFamily = MonoFont, fontSize = 13.sp)
        }
        Slider(
            value = value,
            onValueChange = { v ->
                value = v
                val anchors = vm.layerAnchors(slot)
                anchors[speedIdx] = v
                vm.previewLayerAnchors(slot, anchors)
            },
            valueRange = 0f..1f,
            colors = flatSliderColors()
        )
    }
}
