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
 * Loads stems from assets/soundtrack/<genre id>/<key>/<layer>_<n>.<ext> (keyed layers) and
 * assets/soundtrack/<genre id>/drums/drums_<kind>_<n>.<ext>. Extension can be ogg, wav, flac, mp3 or m4a.
 * Everything is converted to the engine format once and kept in a ~72 MB LRU cache shared across genres
 * (cache keys are prefixed with the genre id, so switching genres never serves the wrong loop length).
 */
@Singleton
class SoundtrackRepository @Inject constructor(@ApplicationContext private val context: Context) {

    private val cache = object : LruCache<String, ShortArray>(72 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ShortArray) = value.size * 2
    }

    suspend fun stem(profile: SoundProfile, slot: StemSlot, key: MusicKey, variant: Int): ShortArray =
        withContext(Dispatchers.IO) {
            val dir = "soundtrack/${profile.id}/" + if (slot.keyed) key.dir else "drums"
            val name = "${slot.filePrefix}_${variant + 1}"
            val base = "${profile.id}/$dir/$name"
            synchronized(cache) { cache.get(base) } ?: run {
                val file = context.assets.list(dir)?.firstOrNull { it.substringBeforeLast('.') == name }
                    ?: error("Missing stem: $dir/$name.(ogg|wav|flac|mp3|m4a)")
                val loop = PcmFormat.toLoop(AudioDecoder.decode(context, "$dir/$file"), profile.loopFrames)
                synchronized(cache) { cache.put(base, loop) }
                loop
            }
        }
}
