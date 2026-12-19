package app.dashboard.ui.dashboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.dashboard.i18n.Lang
import app.dashboard.i18n.L

/**
 * 声の操作（押して話す）。Android の SpeechRecognizer を、押している間ではなく「1 文聞いて終わり」で使う。
 * 端末の認識を優先する（EXTRA_PREFER_OFFLINE）。音声は保存せず、このアプリからは外へ送らない。
 * [start] で聞き始め、結果（候補の文）を [onResult] へ。聞き取れなかった・使えないときは [onProblem]。
 */
class VoiceInput(
    private val context: Context,
    private val onResult: (List<String>) -> Unit,
    private val onProblem: (String) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    var listening by mutableStateOf(false)
        private set

    fun start() {
        if (listening) { stop(); return }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onProblem(L("この端末には音声認識がありません（Google の音声認識が必要です）", "This device has no speech recognizer (Google's is needed)"))
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                listening = false
                // 何も話さなかった・聞き取れなかったは静かに終える
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    onProblem(L("音声認識でエラーになりました（コード $error）", "Speech recognition failed (code $error)"))
                }
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.filter { it.isNotBlank() }.orEmpty()
                if (list.isNotEmpty()) onResult(list)
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Lang.current == Lang.JA) "ja-JP" else "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        listening = true
        r.startListening(intent)
    }

    fun stop() {
        recognizer?.stopListening()
        listening = false
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
        listening = false
    }
}

/** マイクの権限を（初回だけ）求めてから聞く、フッターのボタンの押したときの動き。 */
@Composable
fun rememberVoice(onResult: (List<String>) -> Unit, onProblem: (String) -> Unit): Pair<VoiceInput, () -> Unit> {
    val context = LocalContext.current
    val input = remember { VoiceInput(context, onResult, onProblem) }
    DisposableEffect(Unit) { onDispose { input.release() } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) input.start() else onProblem(L("マイクの権限が許可されていません", "Microphone permission was denied"))
    }
    val press: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) input.start()
        else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
    return input to press
}
