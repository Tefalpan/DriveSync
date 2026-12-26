package com.example.adaptivedrive.data

import android.content.Context
import com.example.adaptivedrive.domain.Genres
import com.example.adaptivedrive.domain.StemSlot
import com.example.adaptivedrive.domain.VehicleMode
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the person's choices across app restarts: which genre and vehicle mode are selected,
 * whether tempo is locked (and to what value), and any "Pro Settings" layer-buildup overrides.
 * Buildup overrides are scoped per (genre, vehicle mode) - a bike's and a car's edits are numbers at
 * the same anchor INDEX but very different real speeds, so they must never bleed into each other.
 * Plain SharedPreferences - small amounts of simple data, no need for anything heavier.
 */
@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("adaptive_drive_settings", Context.MODE_PRIVATE)

    var selectedGenreId: String
        get() = prefs.getString(KEY_GENRE, Genres.DEFAULT.id) ?: Genres.DEFAULT.id
        set(value) = prefs.edit().putString(KEY_GENRE, value).apply()

    var selectedVehicleModeId: String
        get() = prefs.getString(KEY_VEHICLE, VehicleMode.CAR.id) ?: VehicleMode.CAR.id
        set(value) = prefs.edit().putString(KEY_VEHICLE, value).apply()

    fun bpmLockEnabled(genreId: String): Boolean = prefs.getBoolean("$KEY_BPM_LOCK_ON.$genreId", false)
    fun bpmLockValue(genreId: String, fallback: Float): Float =
        prefs.getFloat("$KEY_BPM_LOCK_VALUE.$genreId", fallback)

    fun setBpmLock(genreId: String, enabled: Boolean, value: Float) {
        prefs.edit()
            .putBoolean("$KEY_BPM_LOCK_ON.$genreId", enabled)
            .putFloat("$KEY_BPM_LOCK_VALUE.$genreId", value)
            .apply()
    }

    /** Null if the person has never edited this genre+mode's buildup (caller falls back to the default). */
    fun customLayers(genreId: String, modeId: String): Map<StemSlot, FloatArray>? {
        val json = prefs.getString(layersKey(genreId, modeId), null) ?: return null
        return try {
            val obj = JSONObject(json)
            StemSlot.values().associateWith { slot ->
                val arr = obj.optJSONArray(slot.name)
                if (arr == null) FloatArray(VehicleMode.ANCHOR_COUNT)
                else FloatArray(VehicleMode.ANCHOR_COUNT) { i -> arr.optDouble(i, 0.0).toFloat() }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun saveCustomLayers(genreId: String, modeId: String, table: Map<StemSlot, FloatArray>) {
        val obj = JSONObject()
        for ((slot, anchors) in table) obj.put(slot.name, JSONArray(anchors.map { it.toDouble() }))
        prefs.edit().putString(layersKey(genreId, modeId), obj.toString()).apply()
    }

    fun resetCustomLayers(genreId: String, modeId: String) {
        prefs.edit().remove(layersKey(genreId, modeId)).apply()
    }

    private fun layersKey(genreId: String, modeId: String) = "$KEY_LAYERS.$genreId.$modeId"

    private companion object {
        const val KEY_GENRE = "selected_genre"
        const val KEY_VEHICLE = "selected_vehicle_mode"
        const val KEY_BPM_LOCK_ON = "bpm_lock_on"
        const val KEY_BPM_LOCK_VALUE = "bpm_lock_value"
        const val KEY_LAYERS = "custom_layers"
    }
}
