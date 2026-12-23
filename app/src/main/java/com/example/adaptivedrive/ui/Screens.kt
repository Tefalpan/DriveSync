package com.example.adaptivedrive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.adaptivedrive.AdaptiveUiState
import com.example.adaptivedrive.SimulatorState
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.SpeedLayers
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
        val tabs = listOf(
            "Drive" to "\uD83D\uDE97", "Simulator" to "\uD83C\uDF9B",
            "Keys" to "\uD83C\uDFBC", "Settings" to "\u2699\uFE0F"
        )

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(
                    containerColor = SurfaceDark,
                    tonalElevation = 0.dp,
                    windowInsets = NavigationBarDefaults.windowInsets
                ) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Text(icon, fontSize = 20.sp) },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                unselectedIconColor = Color.White.copy(alpha = 0.55f),
                                unselectedTextColor = Color.White.copy(alpha = 0.55f)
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
                    2 -> KeysScreen(ui, vm)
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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) { content() }
}

private val dim @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

@Composable
private fun DriveScreen(ui: AdaptiveUiState, vm: MainViewModel, onRequestPermissions: () -> Unit) {
    Page {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ui.genre.label.uppercase(), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                Text(ui.key.label, fontSize = 30.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(ui.drivingState.label)
                    Pill("${ui.bpm.toInt()} BPM" + if (ui.bpmLockEnabled) " \uD83D\uDD12" else "")
                    Pill(ui.section.label)
                }
                Text("${ui.speedKmh.toInt()} km/h", color = dim, fontSize = 13.sp)
                Text(
                    when {
                        ui.simulatorActive -> "Source: simulator"
                        ui.sensorOnly -> "No GPS speed, using motion sensors only"
                        ui.gpsLocked -> "GPS locked"
                        else -> "Waiting for GPS…"
                    },
                    fontSize = 12.sp, color = dim
                )
                if (ui.autoAdapt) {
                    Text(
                        "Next key change: ~2-3 min at a steady speed, or crossing a speed limit" +
                            (ui.keyReason?.let { " · last change: $it" } ?: ""),
                        fontSize = 12.sp, color = dim
                    )
                }
            }
        }

        if (!ui.locationGranted && !ui.simulatorActive) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Location permission is off. Music will adapt to motion only.")
                    GlassButton("Grant location", onRequestPermissions, filled = false)
                }
            }
        }
        ui.note?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassButton(
                if (ui.isPlaying) "\u23F8  Pause" else "\u25B6  Play",
                vm::togglePlay, Modifier.weight(1f)
            )
            GlassButton("\u23ED  Change key", vm::nextVibe, Modifier.weight(1f), filled = false)
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto key changes")
                    Text("Off = key stays locked", fontSize = 12.sp, color = dim)
                }
                Switch(checked = ui.autoAdapt, onCheckedChange = { vm.toggleAutoAdapt() }, colors = switchColors())
            }
        }

        Text("STEM MIXER", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StemSlot.values().forEach { slot ->
                    val level = (ui.levels[slot] ?: 0f).coerceIn(0f, 1f)
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(slot.label)
                            Text("${(level * 100).toInt()}%", color = dim)
                        }
                        LinearProgressIndicator(
                            progress = { level }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.08f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String) {
    GlassChip(text, selected = false, onClick = {})
}

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.primary,
    checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
)

@Composable
private fun SimulatorScreen(ui: AdaptiveUiState, sim: SimulatorState, vm: MainViewModel) {
    Page {
        Text("Drive simulator", fontSize = 22.sp)
        Text(
            "Enable the simulator, press Play, then use presets or sliders. Drag Speed to feel the layers " +
                "fade in and out; Corner triggers the filter sweep.",
            color = dim
        )
        GlassCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Use simulator instead of sensors", Modifier.weight(1f))
                Switch(checked = sim.enabled, onCheckedChange = { v -> vm.updateSim { it.copy(enabled = v) } }, colors = switchColors())
            }
        }
        GlassButton(if (ui.isPlaying) "\u23F8  Pause" else "\u25B6  Play", vm::togglePlay, Modifier.fillMaxWidth())

        Text("Belgian speed limits", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(0f, 30f, 50f, 70f, 90f, 120f).forEach { kmh ->
                GlassChip(
                    if (kmh == 0f) "0" else kmh.toInt().toString(),
                    selected = false,
                    onClick = { vm.updateSim { it.copy(enabled = true, trafficPattern = false, speedKmh = kmh) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            GlassButton("Traffic", { vm.updateSim { it.copy(enabled = true, trafficPattern = true) } }, Modifier.weight(1f), filled = false)
            GlassButton("Spirited", { vm.updateSim { it.copy(enabled = true, trafficPattern = false, speedKmh = 115f, longG = 0.15f, latG = 0.35f) } }, Modifier.weight(1f), filled = false)
        }
        GlassButton("\u21AA  Corner (filter sweep only - no key change)", vm::simulateTurn, Modifier.fillMaxWidth(), filled = false)

        LabeledSlider("Speed", "${sim.speedKmh.toInt()} km/h", sim.speedKmh, 0f..200f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(speedKmh = v) }
        }
        LabeledSlider("Accelerate (+) / brake (−)", "%.2f g".format(sim.longG), sim.longG, -0.6f..0.6f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(longG = v) }
        }
        LabeledSlider("Cornering", "%.2f g".format(sim.latG), sim.latG, 0f..0.8f, !sim.trafficPattern) { v ->
            vm.updateSim { it.copy(latG = v) }
        }
        if (sim.trafficPattern) Text("Traffic pattern is driving speed and acceleration automatically.", fontSize = 12.sp)

        Text(
            "Now: ${ui.drivingState.label} · ${ui.key.label} · ${ui.bpm.toInt()} BPM · ${ui.section.label} · " +
                "intensity ${(ui.intensity * 100).toInt()}% · steady ${ui.steadySecs} s",
            color = MaterialTheme.colorScheme.secondary
        )
    }
}

@Composable
private fun LabeledSlider(
    title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title); Text(value)
        }
        Slider(value = v, onValueChange = onChange, valueRange = range, enabled = enabled, colors = glassSliderColors())
    }
}

@Composable
private fun KeysScreen(ui: AdaptiveUiState, vm: MainViewModel) {
    Page {
        Text(ui.genre.label, fontSize = 22.sp)
        Text(ui.genre.blurb, color = dim)
        Text(
            "Five related keys. Tap one to jump there and lock it; switch auto key changes back on " +
                "from the Drive tab.",
            color = dim
        )
        MusicKey.values().forEach { key ->
            val active = ui.key == key
            GlassCard(Modifier.fillMaxWidth(), selected = active, onClick = { vm.jumpToKey(key) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(key.label, fontSize = 18.sp)
                        if (active) Text("Now", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                    }
                    Text("Modulates to: " + key.neighbors.joinToString(", ") { it.label }, fontSize = 13.sp, color = dim)
                }
            }
        }
        Text(
            "Layers: pad, bass, melody, lead, vocal chops, and light/full drums. Each has alternative loops " +
                "that rotate every loop, plus a longer build/groove/peak/breakdown arrangement cycle.",
            fontSize = 12.sp, color = dim
        )
    }
}

@Composable
private fun SettingsScreen(ui: AdaptiveUiState, vm: MainViewModel) {
    Page {
        Text("Settings", fontSize = 22.sp)

        Text("GENRE", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        ui.availableGenres.forEach { profile ->
            val active = ui.genre.id == profile.id
            GlassCard(Modifier.fillMaxWidth(), selected = active, onClick = { vm.selectGenre(profile) }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(profile.label, fontSize = 16.sp)
                        Text("${profile.baseBpm.toInt()} BPM" + if (active) " · Playing" else "", fontSize = 12.sp, color = dim)
                    }
                    Text(profile.blurb, fontSize = 12.sp, color = dim)
                }
            }
        }

        Divider(Modifier.padding(vertical = 4.dp), color = Color.White.copy(alpha = 0.08f))

        Text("TEMPO", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        Text(
            "Varispeed BPM changes the pitch a little. Lock it to a fixed value if you'd rather the tone " +
                "never shifts.",
            fontSize = 12.sp, color = dim
        )
        GlassCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Lock BPM", Modifier.weight(1f))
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

        Divider(Modifier.padding(vertical = 4.dp), color = Color.White.copy(alpha = 0.08f))

        Text("PRO: SOUND BUILDUP", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        Text(
            "What plays at each speed, for ${ui.genre.label} - including standing still (0). Pick a " +
                "speed, then drag each layer's level for it, and tap Save when you're happy.",
            fontSize = 12.sp, color = dim
        )
        var speedIdx by remember(ui.genre.id) { mutableIntStateOf(0) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            items(SpeedLayers.ANCHORS_KMH.size) { i ->
                val kmh = SpeedLayers.ANCHORS_KMH[i]
                GlassChip(if (kmh == 0f) "0" else kmh.toInt().toString(), selected = speedIdx == i, onClick = { speedIdx = i })
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StemSlot.values().forEach { slot ->
                    ProLayerSlider(vm, slot, ui.genre.id, speedIdx)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GlassButton(
                "\uD83D\uDCBE  Save", vm::saveLayerEdits, Modifier.weight(1f),
                enabled = ui.hasUnsavedLayerEdits
            )
            if (ui.layersCustomised) {
                GlassButton("Reset to default", vm::resetLayers, Modifier.weight(1f), filled = false)
            }
        }
        if (ui.hasUnsavedLayerEdits) {
            Text("You have unsaved buildup changes for ${ui.genre.label}.", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun ProLayerSlider(vm: MainViewModel, slot: StemSlot, genreId: String, speedIdx: Int) {
    // Re-seeds from the saved value whenever the genre or the selected speed changes; keeps the
    // user's in-progress drag otherwise (vm.layerAnchors() is a snapshot, not an observed flow).
    var value by remember(genreId, speedIdx, slot) { mutableFloatStateOf(vm.layerAnchors(slot)[speedIdx]) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(slot.label)
            Text("${(value * 100).toInt()}%", color = dim)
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
            colors = glassSliderColors()
        )
    }
}
