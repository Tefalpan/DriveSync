package com.example.adaptivedrive.data

import android.content.Context
import android.util.LruCache
import com.example.adaptivedrive.audio.AudioDecoder
import com.example.adaptivedrive.audio.PcmFormat
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.StemSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads stems from, in order: an imported/override file in [CustomSoundtrackStore], or
 * assets/soundtrack/<genre id>/<key>/<layer>_<n>.<ext> (keyed layers) / .../drums/drums_<kind>_<n>.<ext>
 * for a built-in genre. Extension can be ogg, wav, flac, mp3 or m4a. Everything is converted to the
 * engine format once and kept in a ~72 MB LRU cache shared across genres (cache keys are prefixed
 * with the genre id, so switching genres never serves the wrong loop length).
 */
@Singleton
class SoundtrackRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val custom: CustomSoundtrackStore
) {
    private val cache = object : LruCache<String, ShortArray>(72 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ShortArray) = value.size * 2
    }

    suspend fun stem(profile: SoundProfile, slot: StemSlot, key: MusicKey, variant: Int): ShortArray =
        withContext(Dispatchers.IO) {
            val cacheKey = cacheKey(profile.id, slot, key, variant)
            synchronized(cache) { cache.get(cacheKey) } ?: run {
                val k = if (slot.keyed) key else null
                val override = custom.findFile(profile.id, k, slot, variant)
                val pcm = if (override != null) {
                    AudioDecoder.decodeFile(override)
                } else {
                    val dir = "soundtrack/${profile.id}/" + if (slot.keyed) key.dir else "drums"
                    val name = "${slot.filePrefix}_${variant + 1}"
                    val file = context.assets.list(dir)?.firstOrNull { it.substringBeforeLast('.') == name }
                        ?: error("Missing stem: $dir/$name.(ogg|wav|flac|mp3|m4a)")
                    AudioDecoder.decode(context, "$dir/$file")
                }
                val loop = PcmFormat.toLoop(pcm, profile.loopFrames)
                synchronized(cache) { cache.put(cacheKey, loop) }
                loop
            }
        }

    /** Call after an import/revert so the next load re-decodes instead of serving the stale cached one. */
    fun invalidate(profile: SoundProfile, slot: StemSlot, key: MusicKey, variant: Int) {
        synchronized(cache) { cache.remove(cacheKey(profile.id, slot, key, variant)) }
    }

    /** True if this slot has either an override or (for a built-in genre) a bundled asset. */
    private fun assetHasFile(profile: SoundProfile, key: MusicKey?, slot: StemSlot, variant: Int): Boolean {
        val dir = "soundtrack/${profile.id}/" + if (key != null) key.dir else "drums"
        val name = "${slot.filePrefix}_${variant + 1}"
        return context.assets.list(dir)?.any { it.substringBeforeLast('.') == name } == true
    }

    /** Which of the five keys are fully playable for this genre right now (see [CustomSoundtrackStore.readyKeys]). */
    fun readyKeys(profile: SoundProfile): Set<MusicKey> =
        custom.readyKeys(profile) { key, slot, variant -> assetHasFile(profile, key, slot, variant) }

    private fun cacheKey(genreId: String, slot: StemSlot, key: MusicKey, variant: Int) =
        "$genreId/${if (slot.keyed) key.dir else "drums"}/${slot.filePrefix}_${variant + 1}"
}
