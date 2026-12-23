package com.mememic.app

import android.media.AudioTrack
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Feeds a PCM file into a MODE_STREAM AudioTrack in small pieces. Release with [release]. */
object LocalPlay {
    fun stream(t: AudioTrack, file: File) {
        Thread {
            runCatching {
                file.inputStream().use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val bb = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.nativeOrder())
                        while (bb.hasRemaining()) {
                            synchronized(t) {
                                if (t.state != AudioTrack.STATE_INITIALIZED) return@Thread
                                if (t.write(bb, bb.remaining(), AudioTrack.WRITE_NON_BLOCKING) < 0) return@Thread
                            }
                            if (bb.hasRemaining()) Thread.sleep(20)
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun release(t: AudioTrack) = synchronized(t) { runCatching { t.pause(); t.flush() }; runCatching { t.release() } }
}
