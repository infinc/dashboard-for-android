package app.dashboard.data

import java.text.Normalizer

/** 声で動かせる操作。 */
sealed interface VoiceAction {
    data class Timer(val minutes: Int) : VoiceAction
    data object StopTimer : VoiceAction

    /** [on] が null なら切り替え。 */
    data class Privacy(val on: Boolean?) : VoiceAction
    data class Preset(val id: String) : VoiceAction

    /** [card] は [CardLayout.Card] の名前（全画面を開ける RADAR・NEWS・PHOTOS・CRYPTO・FLIGHTS・SHIPS・CAMERA）。 */
    data class Open(val card: String) : VoiceAction
    data object Close : VoiceAction

    /** "play" | "pause" | "next" | "previous"。 */
    data class Spotify(val action: String) : VoiceAction
}

/**
 * 聞き取った文を操作に直す（純粋な関数）。日本語と英語。全角・半角・ひらがな・カタカナ・大文字小文字のゆれは吸収する。
 * 音声は端末の外へ出さない（認識は端末の SpeechRecognizer。この関数は文字だけを見る）。
 */
object VoiceCommands {

    /** 候補を上から試し、最初に操作として読めたもの。 */
    fun parseAny(candidates: List<String>, presets: List<RemotePreset>): VoiceAction? =
        candidates.firstNotNullOfOrNull { parse(it, presets) }

    fun parse(text: String, presets: List<RemotePreset>): VoiceAction? {
        val t = normalize(text)
        if (t.isEmpty()) return null
        timer(t)?.let { return it }
        if (has(t, "プライバシー", "privacy")) {
            return VoiceAction.Privacy(
                when {
                    has(t, "オフ", "きって", "切", "解除", "おわ", "終", "はずし", "外", "off", "disable", "stop", "end") -> false
                    has(t, "オン", "いれ", "入れ", "つけ", "かけ", "して", "on", "enable", "start", "begin") -> true
                    else -> null
                },
            )
        }
        // プリセット名は長いものを先に（「夜」と「夜更かし」）
        val switchWord = has(t, "プリセット", "きりかえ", "切り替え", "切替", "にして", "にかえ", "に変え", "preset", "switch", "change")
        if (switchWord) {
            presets.filter { normalize(it.name).isNotEmpty() }.sortedByDescending { normalize(it.name).length }
                .firstOrNull { t.contains(normalize(it.name)) }?.let { return VoiceAction.Preset(it.id) }
        }
        if (has(t, "とじ", "閉じ", "もどっ", "戻っ", "もどる", "戻る", "ホーム", "close", "go back", "home")) return VoiceAction.Close
        if (has(t, "全画面", "ぜんがめん", "ひらい", "開い", "みせ", "見せ", "表示", "ひょうじ", "だして", "出して", "open", "show", "full")) {
            CARD_WORDS.firstOrNull { (words, _) -> has(t, *words) }?.let { return VoiceAction.Open(it.second) }
        }
        return when {
            has(t, "つぎのきょく", "次の曲", "つぎの", "次の", "next", "skip") -> VoiceAction.Spotify("next")
            has(t, "まえのきょく", "前の曲", "まえの", "前の", "previous", "last song", "go back one") -> VoiceAction.Spotify("previous")
            has(t, "一時停止", "いちじていし", "とめて", "止めて", "ポーズ", "pause") -> VoiceAction.Spotify("pause")
            has(t, "再生", "さいせい", "ながして", "流して", "play", "resume") && has(t, "曲", "きょく", "音楽", "おんがく", "スポティファイ", "spotify", "music", "song", "play") -> VoiceAction.Spotify("play")
            else -> null
        }
    }

    private val CARD_WORDS = listOf(
        arrayOf("あまぐも", "雨雲", "レーダー", "れーだー", "radar", "rain") to "RADAR",
        arrayOf("にゅーす", "ニュース", "news") to "NEWS",
        arrayOf("しゃしん", "写真", "ふぉと", "フォト", "photo", "picture") to "PHOTOS",
        arrayOf("かめら", "カメラ", "camera") to "CAMERA",
        arrayOf("ひこうき", "飛行機", "flight", "plane") to "FLIGHTS",
        arrayOf("せんぱく", "船", "ふね", "ship") to "SHIPS",
        arrayOf("あんごう", "暗号", "crypto", "bitcoin") to "CRYPTO",
    )

    private val DIGITS = Regex("""(\d{1,3})""")

    private fun timer(t: String): VoiceAction? {
        if (!has(t, "たいまー", "タイマー", "timer")) return null
        if (has(t, "とめ", "止め", "けし", "消し", "すとっぷ", "ストップ", "きゃんせる", "キャンセル", "stop", "cancel", "off", "reset")) return VoiceAction.StopTimer
        val n = DIGITS.find(t)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val hours = has(t, "じかん", "時間", "hour")
        val minutes = if (hours) n * 60 else n
        return minutes.takeIf { it in 1..720 }?.let { VoiceAction.Timer(it) }
    }

    private fun has(t: String, vararg words: String): Boolean = words.any { t.contains(normalize(it)) }

    /** 全角半角・大文字小文字をそろえ、カタカナをひらがなにして、空白と記号を落とす。 */
    fun normalize(s: String): String {
        val nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
        val sb = StringBuilder(nfkc.length)
        for (ch in nfkc) {
            when {
                ch in 'ァ'..'ヶ' -> sb.append((ch.code - 0x60).toChar())
                ch.isWhitespace() || ch in "、。,.!?！？「」『』・ー～~" -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
