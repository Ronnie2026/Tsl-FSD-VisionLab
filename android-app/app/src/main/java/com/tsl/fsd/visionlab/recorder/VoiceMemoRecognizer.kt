package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.VoiceMemoEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 录制阶段语音自动识别器：
 * 持续监听驾驶员口述备注（如「进小区东门」「前方左转」），记录对应视频时间点，
 * 方便长视频回放时按语音书签直接跳转定位。
 */
class VoiceMemoRecognizer(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var recordStartMs = 0L
    private var utteranceStartSec = 0.0

    private val _statusText = MutableStateFlow("语音备注待机")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _memos = MutableStateFlow<List<VoiceMemoEntry>>(emptyList())
    val memos: StateFlow<List<VoiceMemoEntry>> = _memos.asStateFlow()

    fun start(recordingStartElapsedMs: Long) {
        mainHandler.post {
            recordStartMs = recordingStartElapsedMs
            _memos.value = emptyList()
            _partialText.value = ""
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _statusText.value = "当前设备未启用系统语音识别服务"
                active = false
                return@post
            }
            active = true
            _statusText.value = "正在监听语音备注..."
            beginListeningOnMain()
        }
    }

    fun stop() {
        mainHandler.post {
            active = false
            mainHandler.removeCallbacksAndMessages(null)
            runCatching { recognizer?.stopListening() }
            runCatching { recognizer?.destroy() }
            recognizer = null
            _partialText.value = ""
            _statusText.value = "语音备注已停止"
        }
    }

    private fun beginListeningOnMain() {
        if (!active) return
        runCatching { recognizer?.destroy() }
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (sr == null) {
            _statusText.value = "系统语音识别初始化失败"
            active = false
            return
        }
        recognizer = sr
        utteranceStartSec = currentElapsedSec()

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _statusText.value = "语音监听中（可直接口述路段备注）"
            }

            override fun onBeginningOfSpeech() {
                utteranceStartSec = currentElapsedSec()
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val top = list?.firstOrNull()?.trim().orEmpty()
                if (top.isNotEmpty()) {
                    _partialText.value = top
                }
            }

            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = list?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    val cmd = inferSuggestedCommand(text)
                    val entry = VoiceMemoEntry(
                        videoSeconds = utteranceStartSec,
                        text = text,
                        suggestedCommand = cmd.wireName
                    )
                    _memos.value = _memos.value + entry
                    AppLogManager.i("VoiceMemo", "语音备注 @ ${utteranceStartSec}s: $text (${cmd.shortCode})")
                }
                _partialText.value = ""
                scheduleRestart(220L)
            }

            override fun onError(error: Int) {
                _partialText.value = ""
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        _statusText.value = "缺少麦克风权限，语音备注未开启"
                        active = false
                    }
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        scheduleRestart(250L)
                    }
                    else -> {
                        _statusText.value = "语音识别重连中 (code=$error)"
                        scheduleRestart(600L)
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { sr.startListening(intent) }.onFailure { err ->
            AppLogManager.w("VoiceMemo", "startListening failed: ${err.message}")
            scheduleRestart(800L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!active) return
        mainHandler.postDelayed({
            if (active) beginListeningOnMain()
        }, delayMs)
    }

    private fun currentElapsedSec(): Double {
        val elapsedMs = (SystemClock.elapsedRealtime() - recordStartMs).coerceAtLeast(100L)
        return (elapsedMs / 100.0).toInt() / 10.0
    }

    companion object {
        fun inferSuggestedCommand(text: String): CommandType {
            val clean = text.trim()
            return when {
                clean.contains("左转") || clean.contains("往左") || clean.contains("向左") -> CommandType.LEFT_TURN
                clean.contains("右转") || clean.contains("往右") || clean.contains("向右") -> CommandType.RIGHT_TURN
                clean.contains("直行") || clean.contains("直走") || clean.contains("往前") -> CommandType.STRAIGHT
                else -> CommandType.NONE
            }
        }
    }
}
