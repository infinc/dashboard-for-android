package app.dashboard.data

import kotlinx.serialization.Serializable

/**
 * スマホ向けリモコン（Web の /remote）から画面側へ送る操作。タイマーは画面（DashboardViewModel）が持つので、
 * [AppGraph.remoteCommands] に流して、画面が受けて動かす。プリセットの切り替えとプライバシーモードは画面を通らず直接行う。
 */
sealed interface RemoteCommand {
    /** [minutes] 分のタイマーを始める。 */
    data class StartTimer(val minutes: Int) : RemoteCommand

    /** タイマーを止める（鳴っているときは鳴り止ませる）。 */
    data object StopTimer : RemoteCommand
}

/** 画面が公開するタイマーの状態（リモコンの表示用）。[mode] は "idle" | "running" | "ringing"。 */
data class RemoteTimer(val mode: String = "idle", val endAt: Long = 0)

@Serializable
data class RemotePreset(val id: String, val name: String)

@Serializable
data class RemoteTimerView(val mode: String, val remainingSec: Long = 0)

@Serializable
data class RemoteState(
    val presets: List<RemotePreset>,
    val active: String,
    val timer: RemoteTimerView,
    val privacy: Boolean,
    /** 画面が動いていない（操作を受けられない）。 */
    val screenReady: Boolean,
)

@Serializable
data class RemotePresetRequest(val id: String)

@Serializable
data class RemoteTimerRequest(val action: String, val minutes: Int = 5)

@Serializable
data class RemotePrivacyRequest(val on: Boolean? = null)
