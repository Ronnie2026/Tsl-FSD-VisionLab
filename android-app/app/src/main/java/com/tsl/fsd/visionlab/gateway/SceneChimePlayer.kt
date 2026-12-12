package com.tsl.fsd.visionlab.gateway

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.tsl.fsd.visionlab.engine.SceneChime
import com.tsl.fsd.visionlab.logging.AppLogManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Short, softly decaying notes. Never flush the turn-by-turn speech queue. */
internal class SceneChimePlayer {
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    @Volatile private var closed = false

    fun play(cue: SceneChime) {
        handler.post {
            if (closed) return@post
            runCatching {
                track?.release()
                val samples = synthesize(cue)
                val sound = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2).build()
                track = sound
                check(sound.write(samples, 0, samples.size) == samples.size)
                sound.play()
                handler.postDelayed({
                    if (track === sound) {
                        sound.release()
                        track = null
                    }
                }, 900L)
            }.onFailure {
                track?.release()
                track = null
                AppLogManager.e("SceneChime", "播放提示音失败", it)
            }
        }
    }

    fun release() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        track?.release()
        track = null
    }

    companion object {
        private const val RATE = 24000

        internal fun synthesize(cue: SceneChime): ShortArray {
            val twoNotes = cue == SceneChime.ASSISTED
            val pcm = ShortArray(if (twoNotes) 12480 else 8400)
            fun note(start: Int, hz: Double) {
                for (i in start until pcm.size) {
                    val t = (i - start).toDouble() / RATE
                    val phase = 2 * PI * hz * t
                    val envelope = minOf(1.0, t / 0.008, (pcm.size - 1 - i) / 480.0) * exp(-10 * t)
                    pcm[i] = (pcm[i] + 12000 * envelope * (sin(phase) + 0.14 * sin(2 * phase))).toInt().toShort()
                }
            }
            note(0, 880.0)
            if (twoNotes) note(4080, 659.25)
            return pcm
        }
    }
}
