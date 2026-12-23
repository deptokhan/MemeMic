package com.mememic.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs

/**
 * Sound library. Every sound is stored decoded as raw 48 kHz mono 16-bit PCM (files/sounds/<id>.pcm),
 * which is exactly what the mixer in [ShellService] consumes, so playing is instant.
 */
object SoundStore {
    data class Sound(val id: String, val name: String, val fav: Boolean = false, val list: String = "")

    private const val MAX_SECONDS = 600
    private const val SR = ShellService.SR

    private fun dir(ctx: Context) = File(ctx.filesDir, "sounds").apply { mkdirs() }
    private fun index(ctx: Context) = File(dir(ctx), "index.json")
    fun pcmFile(ctx: Context, s: Sound) = File(dir(ctx), "${s.id}.pcm")
    fun imageFile(ctx: Context, id: String) = File(dir(ctx), "$id.jpg")

    fun image(ctx: Context, id: String): Bitmap? = imageFile(ctx, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }

    /** Save a small copy of the chosen picture for this sound */
    fun setImage(ctx: Context, id: String, uri: Uri) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 320) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("Couldn't read that picture")
        imageFile(ctx, id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    fun durationMs(ctx: Context, s: Sound) = pcmFile(ctx, s).length() / 2 * 1000 / SR

    @Synchronized
    fun list(ctx: Context): List<Sound> = runCatching {
        val a = JSONArray(index(ctx).readText())
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Sound(o.getString("id"), o.getString("name"), o.optBoolean("fav"), o.optString("list")) } }
            .filter { pcmFile(ctx, it).exists() }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(ctx: Context, l: List<Sound>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).apply { if (it.fav) put("fav", true); if (it.list.isNotEmpty()) put("list", it.list) }) }
        val tmp = File(dir(ctx), "index.json.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(index(ctx))
    }

    @Synchronized
    fun delete(ctx: Context, s: Sound) {
        pcmFile(ctx, s).delete(); imageFile(ctx, s.id).delete()
        save(ctx, list(ctx).filter { it.id != s.id })
    }

    @Synchronized
    fun deleteMany(ctx: Context, ids: Set<String>) {
        val all = list(ctx)
        all.filter { it.id in ids }.forEach { pcmFile(ctx, it).delete(); imageFile(ctx, it.id).delete() }
        save(ctx, all.filter { it.id !in ids })
    }

    /** Save a new order (the in-game panel and the main grid follow it) */
    @Synchronized
    fun reorder(ctx: Context, ids: List<String>) {
        val byId = list(ctx).associateBy { it.id }
        val ordered = ids.mapNotNull { byId[it] }
        save(ctx, ordered + byId.values.filter { it.id !in ids })
    }

    /** Star / unstar. Returns the new state. */
    @Synchronized
    fun toggleFav(ctx: Context, id: String): Boolean {
        var now = false
        save(ctx, list(ctx).map { if (it.id == id) it.copy(fav = !it.fav).also { c -> now = c.fav } else it })
        return now
    }

    /** Favourites first (in your order), then the rest */
    fun listFavFirst(ctx: Context): List<Sound> = list(ctx).let { l -> l.filter { it.fav } + l.filter { !it.fav } }

    @Synchronized
    fun rename(ctx: Context, s: Sound, name: String) {
        save(ctx, list(ctx).map { if (it.id == s.id) it.copy(name = name) else it })
    }

    // ---- playlists. Tab keys: "-" = not in any playlist, "" = all, "*" = favourites, anything else = a playlist name
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("playlists", Context.MODE_PRIVATE)

    fun playlists(ctx: Context): List<String> = runCatching {
        val a = JSONArray(prefs(ctx).getString("names", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun setPlaylists(ctx: Context, l: List<String>) = prefs(ctx).edit().putString("names", JSONArray(l).toString()).apply()

    fun tab(ctx: Context): String = (prefs(ctx).getString("tab", "-") ?: "-").let { if (it == "-" || it == "" || it == "*" || it in playlists(ctx)) it else "-" }
    fun setTab(ctx: Context, key: String) = prefs(ctx).edit().putString("tab", key).apply()

    /** Returns false if the name is empty, reserved or already used */
    fun addPlaylist(ctx: Context, name: String): Boolean {
        if (name.isEmpty() || name in listOf("*", "-") || name.equals("New", true) || name.equals("All", true) || playlists(ctx).any { it.equals(name, true) }) return false
        setPlaylists(ctx, playlists(ctx) + name)
        return true
    }

    @Synchronized
    fun renamePlaylist(ctx: Context, old: String, new: String) {
        if (!addPlaylist(ctx, new)) return
        setPlaylists(ctx, playlists(ctx).filter { it != new }.map { if (it == old) new else it })
        save(ctx, list(ctx).map { if (it.list == old) it.copy(list = new) else it })
    }

    @Synchronized
    fun deletePlaylist(ctx: Context, name: String) {
        setPlaylists(ctx, playlists(ctx).filter { it != name })
        save(ctx, list(ctx).map { if (it.list == name) it.copy(list = "") else it })
    }

    @Synchronized
    fun moveTo(ctx: Context, id: String, playlist: String) =
        save(ctx, list(ctx).map { if (it.id == id) it.copy(list = playlist) else it })

    @Synchronized
    fun moveMany(ctx: Context, ids: Set<String>, playlist: String) =
        save(ctx, list(ctx).map { if (it.id in ids) it.copy(list = playlist) else it })

    /** Drag and drop: put sound [id] where [target] is now */
    @Synchronized
    fun reorder(ctx: Context, id: String, target: String) {
        val l = list(ctx).toMutableList()
        val from = l.indexOfFirst { it.id == id }; val to = l.indexOfFirst { it.id == target }
        if (from < 0 || to < 0 || from == to) return
        l.add(to, l.removeAt(from))
        save(ctx, l)
    }

    fun listTab(ctx: Context): List<Sound> {
        val key = tab(ctx)
        return list(ctx).filter { when (key) { "" -> true; "-" -> it.list.isEmpty(); "*" -> it.fav; else -> it.list == key } }
    }

    fun exists(ctx: Context, name: String) = list(ctx).any { it.name.equals(name, ignoreCase = true) }

    /** Decode any audio file Android can read (mp3, wav, ogg, m4a, aac, opus, flac…) and add it. Slow: call off the main thread. */
    fun add(ctx: Context, name: String, src: (MediaExtractor) -> Unit): Sound {
        val pcm = decode(src)
        if (pcm.isEmpty()) throw IllegalStateException("No audio found in that file")
        normalize(pcm)
        val s = Sound(UUID.randomUUID().toString().substring(0, 12), name.trim().ifEmpty { "Sound" })
        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(pcm)
        pcmFile(ctx, s).writeBytes(bb.array())
        synchronized(this) { save(ctx, list(ctx) + s) }
        return s
    }

    /** Add a clip that's already 48 kHz mono PCM (from the recorder) */
    fun addPcm(ctx: Context, name: String, pcm: ShortArray): Sound {
        if (pcm.isEmpty()) throw IllegalStateException("Nothing recorded")
        normalize(pcm)
        val s = Sound(UUID.randomUUID().toString().substring(0, 12), name.trim().ifEmpty { "My clip" })
        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(pcm)
        pcmFile(ctx, s).writeBytes(bb.array())
        synchronized(this) { save(ctx, list(ctx) + s) }
        return s
    }

    /** Cut silence at the start and end (keeps 80 ms of lead-in / tail) */
    fun trimSilence(pcm: ShortArray, threshold: Int = 700): ShortArray {
        val first = pcm.indexOfFirst { abs(it.toInt()) > threshold }
        if (first < 0) return ShortArray(0)
        val last = pcm.indexOfLast { abs(it.toInt()) > threshold }
        val pad = SR * 80 / 1000
        return pcm.copyOfRange(maxOf(0, first - pad), minOf(pcm.size, last + pad))
    }

    fun addUri(ctx: Context, uri: Uri, name: String) = add(ctx, name) { it.setDataSource(ctx, uri, null) }
    fun addFile(ctx: Context, f: File, name: String) = add(ctx, name) { it.setDataSource(f.absolutePath) }

    // ---------------------------------------------------------------- decoding

    private fun decode(src: (MediaExtractor) -> Unit): ShortArray {
        val ex = MediaExtractor()
        try {
            src(ex)
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IllegalStateException("No audio track")
            ex.selectTrack(ti)
            val inFmt = ex.getTrackFormat(ti)
            val codec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(inFmt, null, null, 0)
            codec.start()
            var rate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            val mono = ArrayList<ShortArray>()
            var monoLen = 0L
            val limit = MAX_SECONDS.toLong() * 192000   // generous cap before resampling
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false
            try {
                while (!outDone && monoLen < limit) {
                    if (!inDone) {
                        val ii = codec.dequeueInputBuffer(10000)
                        if (ii >= 0) {
                            val buf = codec.getInputBuffer(ii)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val oi = codec.dequeueOutputBuffer(info, 10000)
                    when {
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        oi >= 0 -> {
                            val ob = codec.getOutputBuffer(oi)!!.order(ByteOrder.LITTLE_ENDIAN)
                            ob.position(info.offset); ob.limit(info.offset + info.size)
                            val frames = info.size / (if (isFloat) 4 else 2) / ch
                            val m = FloatArray(frames)
                            if (isFloat) {
                                val fb = ob.asFloatBuffer()
                                for (i in 0 until frames) { var s = 0f; for (c in 0 until ch) s += fb.get(); m[i] = s / ch * 32767f }
                            } else {
                                val sb = ob.asShortBuffer()
                                for (i in 0 until frames) { var s = 0f; for (c in 0 until ch) s += sb.get(); m[i] = s / ch }
                            }
                            mono += ShortArray(frames) { m[it].toInt().coerceIn(-32768, 32767).toShort() }; monoLen += frames
                            codec.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }; codec.release()
            }
            // join + resample to 48 kHz (linear interpolation is fine for meme clips)
            val all = ShortArray(monoLen.toInt())
            var p = 0
            for (m in mono) { System.arraycopy(m, 0, all, p, m.size); p += m.size }
            val outLen = minOf((all.size.toLong() * SR / rate).toInt(), SR * MAX_SECONDS)
            val out = ShortArray(outLen)
            val step = rate.toDouble() / SR
            for (i in 0 until outLen) {
                val x = i * step
                val i0 = x.toInt().coerceAtMost(all.size - 1)
                val i1 = (i0 + 1).coerceAtMost(all.size - 1)
                val f = (x - i0).toFloat()
                out[i] = (all[i0] * (1 - f) + all[i1] * f).toInt().coerceIn(-32768, 32767).toShort()
            }
            return out
        } finally {
            ex.release()
        }
    }

    /** Bring every clip to the same loudness peak (-1 dBFS) so quiet and loud memes match */
    private fun normalize(pcm: ShortArray) {
        var peak = 1
        for (s in pcm) peak = maxOf(peak, abs(s.toInt()))
        val g = 29000f / peak
        for (i in pcm.indices) pcm[i] = (pcm[i] * g).toInt().coerceIn(-32768, 32767).toShort()
    }
}
