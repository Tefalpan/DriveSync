package com.example.adaptivedrive.data

import android.content.Context
import com.example.adaptivedrive.domain.Genres
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.SpeedLayers
import com.example.adaptivedrive.domain.StemSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where "your own sounds" actually live: imported stem files (app-private storage, so no rebuild is
 * ever needed) and the genres you've created yourself. Works two ways:
 *  - as an OVERRIDE on a built-in genre (a stem here is used instead of the bundled asset for that
 *    slot; delete it and the bundled one comes back), and
 *  - as the ONLY source for a genre you created from scratch (there is no bundled fallback, so a key
 *    only becomes playable once every required layer for it has been imported - see [readyKeys]).
 */
@Singleton
class CustomSoundtrackStore @Inject constructor(@ApplicationContext context: Context) {
    private val root = File(context.filesDir, "custom_soundtrack").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("custom_genres", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- imported stem files

    private fun dirFor(genreId: String, key: MusicKey?): File =
        File(root, "$genreId/${key?.dir ?: "drums"}").apply { mkdirs() }

    private fun baseName(slot: StemSlot, variant: Int) = "${slot.filePrefix}_${variant + 1}"

    /** The stored file for this slot, or null if nothing has been imported/overridden for it. */
    fun findFile(genreId: String, key: MusicKey?, slot: StemSlot, variant: Int): File? {
        val dir = dirFor(genreId, key)
        val name = baseName(slot, variant)
        return dir.listFiles { f -> f.nameWithoutExtension == name }?.firstOrNull()
    }

    fun hasFile(genreId: String, key: MusicKey?, slot: StemSlot, variant: Int): Boolean =
        findFile(genreId, key, slot, variant) != null

    /** Writes (or replaces) the stored file for this slot. [extension] has no leading dot. */
    fun writeFile(genreId: String, key: MusicKey?, slot: StemSlot, variant: Int, bytes: ByteArray, extension: String) {
        val dir = dirFor(genreId, key)
        val name = baseName(slot, variant)
        dir.listFiles { f -> f.nameWithoutExtension == name }?.forEach { it.delete() }
        File(dir, "$name.$extension").writeBytes(bytes)
    }

    fun deleteFile(genreId: String, key: MusicKey?, slot: StemSlot, variant: Int) {
        findFile(genreId, key, slot, variant)?.delete()
    }

    /** Deletes every imported file for a genre (called when the genre itself is deleted). */
    fun deleteAllFiles(genreId: String) {
        File(root, genreId).deleteRecursively()
    }

    // ---------------------------------------------------------------- custom genre metadata

    fun listCustomGenres(): List<SoundProfile> {
        val json = prefs.getString(KEY_GENRES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i -> decodeProfile(arr.getJSONObject(i)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveCustomGenre(profile: SoundProfile) {
        val all = listCustomGenres().filterNot { it.id == profile.id } + profile
        writeGenreList(all)
    }

    fun deleteCustomGenre(id: String) {
        writeGenreList(listCustomGenres().filterNot { it.id == id })
        deleteAllFiles(id)
    }

    private fun writeGenreList(profiles: List<SoundProfile>) {
        val arr = JSONArray()
        for (p in profiles) arr.put(encodeProfile(p))
        prefs.edit().putString(KEY_GENRES, arr.toString()).apply()
    }

    private fun encodeProfile(p: SoundProfile): JSONObject {
        val layersObj = JSONObject()
        for (slot in StemSlot.values()) layersObj.put(slot.name, JSONArray(p.defaultLayers.anchorsFor(slot).map { it.toDouble() }))
        return JSONObject()
            .put("id", p.id).put("label", p.label).put("blurb", p.blurb)
            .put("baseBpm", p.baseBpm.toDouble()).put("minBpm", p.minBpm.toDouble()).put("maxBpm", p.maxBpm.toDouble())
            .put("loopFrames", p.loopFrames)
            .put("layers", layersObj)
            .put("cutoff", JSONArray(p.defaultLayers.cutoffAnchors().map { it.toDouble() }))
            .put("accentPrimary", p.accentPrimary).put("accentSecondary", p.accentSecondary)
    }

    private fun decodeProfile(o: JSONObject): SoundProfile {
        val cutoffArr = o.getJSONArray("cutoff")
        val cutoff = FloatArray(cutoffArr.length()) { cutoffArr.getDouble(it).toFloat() }
        val layersJson = o.getJSONObject("layers")
        val table = StemSlot.values().associateWith { slot ->
            val a = layersJson.getJSONArray(slot.name)
            FloatArray(a.length()) { i -> a.getDouble(i).toFloat() }
        }
        return SoundProfile(
            id = o.getString("id"), label = o.getString("label"), blurb = o.getString("blurb"),
            baseBpm = o.getDouble("baseBpm").toFloat(), minBpm = o.getDouble("minBpm").toFloat(),
            maxBpm = o.getDouble("maxBpm").toFloat(), loopFrames = o.getInt("loopFrames"),
            defaultLayers = SpeedLayers(table, cutoff),
            accentPrimary = o.getLong("accentPrimary"), accentSecondary = o.getLong("accentSecondary")
        )
    }

    /**
     * Which keys are fully playable for this genre right now: every required layer (all variants)
     * has either an imported override or, for a built-in genre, the bundled asset. Built-in genres are
     * therefore always complete for all five keys; a freshly created custom genre starts empty.
     */
    fun readyKeys(profile: SoundProfile, assetHasFile: (MusicKey?, StemSlot, Int) -> Boolean): Set<MusicKey> =
        MusicKey.values().filter { key ->
            StemSlot.values().all { slot ->
                val k = if (slot.keyed) key else null
                (0 until slot.variants).all { v -> hasFile(profile.id, k, slot, v) || assetHasFile(k, slot, v) }
            }
        }.toSet()

    fun isCustom(genreId: String): Boolean = Genres.ALL.none { it.id == genreId }

    private companion object {
        const val KEY_GENRES = "custom_genre_list"
    }
}
