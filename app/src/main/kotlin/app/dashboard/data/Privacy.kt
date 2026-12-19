package app.dashboard.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

/**
 * プライバシーモード（来客のときなど、予定・メモ・写真を一時的に伏せる）。
 * ダッシュボードのフッターの目のボタンと、Web のリモコンから切り替える。再起動しても残す。
 * 伏せるカードは [DisplayConfig.privacyCards]（全部伏せる）と [DisplayConfig.privacyMasked]（ぼかす）。
 * 時刻・経過時間での自動は [DisplayConfig.privacyAuto]（[tick] を常駐のサービスが 15 秒ごとに呼ぶ）。
 */
class PrivacyState(context: Context) {
    private val prefs = context.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean(KEY, false))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    /** 手で（または自動で）オンにした時刻。自動オフの起点（再起動したら、その時から数え直す）。 */
    private var onSince: Long = if (_on.value) System.currentTimeMillis() else 0L

    /** 前回の見回りで、時間帯の中だったか。null = まだ見ていない（起動直後は境目を越えたことにしない）。 */
    private var wasInWindow: Boolean? = null

    fun set(value: Boolean) {
        if (_on.value == value) return
        _on.value = value
        onSince = if (value) System.currentTimeMillis() else 0L
        prefs.edit().putBoolean(KEY, value).apply()
    }

    fun toggle() = set(!_on.value)

    /** このカードをいま全部伏せるか。 */
    fun hides(card: CardLayout.Card, d: DisplayConfig): Boolean = _on.value && card.name in d.privacyCards

    /** このカードをいまぼかすか（全部伏せるカードは含まない）。 */
    fun masks(card: CardLayout.Card, d: DisplayConfig): Boolean =
        _on.value && card.name !in d.privacyCards && card.name in d.privacyMasked

    /** 全部伏せるか、ぼかすか。全画面や通知の本文を出さないかの判定に使う。 */
    fun covers(card: CardLayout.Card, d: DisplayConfig): Boolean = hides(card, d) || masks(card, d)

    /**
     * 自動の見回り。時間帯に入った瞬間にオン、出た瞬間にオフ（手で切り替えた状態は、次の境目まで優先）。
     * 時間帯の外で手でオンにしたときは、[PrivacyAuto.autoOffMinutes] 経ったら戻す。
     */
    fun tick(auto: PrivacyAuto, now: LocalTime = LocalTime.now(), nowMs: Long = System.currentTimeMillis()) {
        val inWindow = inWindow(auto, now)
        if (inWindow != null) {
            val prev = wasInWindow
            wasInWindow = inWindow
            if (prev != null && prev != inWindow) set(inWindow)
            // 時間帯の中では、自動で戻さない
            if (inWindow) return
        } else {
            wasInWindow = null
        }
        if (auto.autoOffMinutes > 0 && _on.value && onSince > 0 && nowMs - onSince >= auto.autoOffMinutes * 60_000L) set(false)
    }

    companion object {
        private const val KEY = "privacyOn"

        fun parseTime(text: String): LocalTime? {
            val m = Regex("""^(\d{1,2}):(\d{2})$""").find(text.trim()) ?: return null
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            return if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
        }

        /** 時間帯の中か。時間帯を決めていない（空・不正・同じ時刻）なら null。夜をまたぐ指定（22:00〜06:00）も扱う。 */
        fun inWindow(auto: PrivacyAuto, now: LocalTime): Boolean? {
            val from = parseTime(auto.scheduleFrom) ?: return null
            val to = parseTime(auto.scheduleTo) ?: return null
            if (from == to) return null
            return if (from.isBefore(to)) !now.isBefore(from) && now.isBefore(to) else !now.isBefore(from) || now.isBefore(to)
        }
    }
}
