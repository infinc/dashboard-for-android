package app.dashboard.data

import app.dashboard.i18n.L
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * 旧暦（太陰太陽暦）・六曜・二十四節気の計算（通信しない）。
 *
 * - 月の初めは新月を含む日（日本時間の日付）。
 * - 月の番号は、その月に含まれる中気（太陽黄経が 30° の倍数になる日）で決める。春分（0°）を含む月が 2 月、夏至が 5 月、秋分が 8 月、冬至が 11 月。
 * - 中気を含まない月は閏月（前の月と同じ番号）。
 * - 六曜は（旧暦の月 + 旧暦の日）を 6 で割った余り。閏月は前の月と同じ番号で数える。
 *
 * 太陽黄経は Meeus『Astronomical Algorithms』25 章の低精度の式（誤差 0.01° 程度 = 十数分）。新月は [Astro]。
 * 節気・中気がちょうど日付の変わり目に来る日だけは、天文台の暦と 1 日ずれることがある。
 */
object Calendrical {

    private const val JST_MS = 9 * 3_600_000L
    private const val DAY_MS = 86_400_000L

    data class OldDate(val month: Int, val day: Int, val leap: Boolean) {
        val text: String get() = L("旧暦 ${if (leap) "閏" else ""}${month}月${day}日", "Lunar ${if (leap) "leap " else ""}${month}/${day}")
    }

    /** 六曜の名前（余り 0〜5）。 */
    private val ROKUYO_JA = listOf("大安", "赤口", "先勝", "友引", "先負", "仏滅")
    private val ROKUYO_EN = listOf("Taian", "Shakkō", "Senshō", "Tomobiki", "Senbu", "Butsumetsu")
    private val ROKUYO_NOTE_JA = listOf(
        "終日吉。何をするにもよい日", "正午のみ吉。ほかは凶（火・刃物に注意）", "午前が吉、午後は凶", "友を引く。朝夕は吉、昼は凶（慶事はよく、葬式は避ける）",
        "午前が凶、午後は吉", "終日凶。万事に控えめに",
    )
    private val ROKUYO_NOTE_EN = listOf(
        "Lucky all day", "Lucky only at noon; mind fire and blades", "Lucky in the morning, unlucky after", "Good for celebrations; avoid funerals",
        "Unlucky in the morning, lucky after", "Unlucky all day",
    )

    data class Rokuyo(val index: Int) {
        val name: String get() = L(ROKUYO_JA[index], ROKUYO_EN[index])
        val note: String get() = L(ROKUYO_NOTE_JA[index], ROKUYO_NOTE_EN[index])
    }

    /** 二十四節気（太陽黄経 0° の春分から 15° ずつ）。 */
    private val TERMS_JA = listOf(
        "春分", "清明", "穀雨", "立夏", "小満", "芒種", "夏至", "小暑", "大暑", "立秋", "処暑", "白露",
        "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至", "小寒", "大寒", "立春", "雨水", "啓蟄",
    )
    private val TERMS_EN = listOf(
        "Spring Equinox", "Clear and Bright", "Grain Rain", "Start of Summer", "Grain Buds", "Grain in Ear", "Summer Solstice", "Minor Heat",
        "Major Heat", "Start of Autumn", "End of Heat", "White Dew", "Autumn Equinox", "Cold Dew", "Frost Descent", "Start of Winter",
        "Minor Snow", "Major Snow", "Winter Solstice", "Minor Cold", "Major Cold", "Start of Spring", "Rain Water", "Awakening of Insects",
    )

    data class Term(val index: Int, val startDay: Long) {
        val name: String get() = L(TERMS_JA[index], TERMS_EN[index])
    }

    data class Info(
        val old: OldDate,
        val rokuyo: Rokuyo,
        /** いまの節気と、その始まりの日（日本時間の通し日）。 */
        val term: Term,
        /** 次の節気。 */
        val next: Term,
        /** 今日の通し日（1970-01-01 からの日数、日本時間）。 */
        val today: Long,
    ) {
        val daysSinceTerm: Int get() = (today - term.startDay).toInt()
        val daysToNext: Int get() = (next.startDay - today).toInt()
    }

    fun dayOf(epochMs: Long): Long = Math.floorDiv(epochMs + JST_MS, DAY_MS)

    fun info(epochMs: Long): Info {
        val day = dayOf(epochMs)
        val old = oldDate(day)
        // その日のうちに越える節気もその日から数えるので、日の終わり（翌日の 0 時）の黄経で決める
        val lon = sunLongitude(dayStartJd(day + 1))
        val idx = Math.floorMod(floor(lon / 15.0).toInt(), 24)
        val term = Term(idx, termStartDay(idx, day))
        val nextIdx = (idx + 1) % 24
        val next = Term(nextIdx, termStartDay(nextIdx, day + 1))
        return Info(old, Rokuyo(Math.floorMod(old.month + old.day, 6)), term, next, day)
    }

    // ---------------------------------------------------------------- 旧暦

    /** 通し日 [day] 以前でいちばん近い新月の日（日本時間の日付）を返す。[k] は新月の通し番号。 */
    private fun newMoonDay(k: Int): Long {
        val ms = ((Astro.newMoonJd(k) - Astro.UNIX_EPOCH_JD) * DAY_MS).toLong()
        return dayOf(ms)
    }

    private fun lunationAtOrBefore(day: Long): Int {
        var k = floor((day + 0.5 - 10957.5 - 0.5) / Astro.SYNODIC_DAYS).toInt() // 2000-01-01 からの目安
        while (newMoonDay(k + 1) <= day) k++
        while (newMoonDay(k) > day) k--
        return k
    }

    /** 月 [k]（新月の通し番号）に中気があれば、その月の番号（1〜12）。無ければ 0（閏月）。 */
    private fun zhongqiMonth(k: Int): Int {
        val a = sunLongitude(dayStartJd(newMoonDay(k)))
        val b = sunLongitude(dayStartJd(newMoonDay(k + 1)))
        val ia = floor(a / 30.0).toInt()
        val ib = floor(b / 30.0).toInt() + if (b < a) 12 else 0
        if (ib == ia) return 0
        val l = Math.floorMod(ib, 12) * 30 // 月の中で越えた中気の黄経
        return (l / 30 + 1) % 12 + 1
    }

    fun oldDate(day: Long): OldDate {
        val k = lunationAtOrBefore(day)
        val d = (day - newMoonDay(k)).toInt() + 1
        val m = zhongqiMonth(k)
        if (m != 0) return OldDate(m, d, leap = false)
        // 中気の無い月（閏月）は、前の月の番号を引き継ぐ
        var p = k - 1
        var pm = zhongqiMonth(p)
        while (pm == 0) { p--; pm = zhongqiMonth(p) }
        return OldDate(pm, d, leap = true)
    }

    // ---------------------------------------------------------------- 太陽黄経・節気

    private fun dayStartJd(day: Long): Double = (day * DAY_MS - JST_MS) / DAY_MS.toDouble() + Astro.UNIX_EPOCH_JD

    /** 太陽の見かけの黄経（度、0〜360）。 */
    fun sunLongitude(jd: Double): Double {
        val t = (jd - 2451545.0) / 36525.0
        val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
        val m = Math.toRadians(357.52911 + 35999.05029 * t - 0.0001537 * t * t)
        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(m) + (0.019993 - 0.000101 * t) * sin(2 * m) + 0.000289 * sin(3 * m)
        val omega = Math.toRadians(125.04 - 1934.136 * t)
        val lon = l0 + c - 0.00569 - 0.00478 * sin(omega)
        return ((lon % 360.0) + 360.0) % 360.0
    }

    /** 節気 [idx] が、[near] の日を含む直近の始まり（その日以前）になる日（日本時間の日付）。[near] より後に始まるものは次の周期ではなく直前のものを返す。 */
    private fun termStartDay(idx: Int, near: Long): Long {
        val target = idx * 15.0
        // near の日の開始時点の黄経から、target までの度数を見積もる（1 日約 1°）
        val lon = sunLongitude(dayStartJd(near))
        var diff = target - lon
        // [-180, 180) に収める
        diff = ((diff + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        var d = near + Math.round(diff / 0.9856)
        // 日の開始の黄経が target 以上になる最初の日を探す（日の開始は 0 時なので、その前日の終わりに越えている）
        fun reached(x: Long): Boolean {
            val l = sunLongitude(dayStartJd(x + 1))
            val rel = ((l - target + 540.0) % 360.0) - 180.0 // 負なら未到達、0 以上は到達
            return rel >= 0
        }
        // 到達した最初の日 = その日の終わり（翌日の 0 時）までに越える日
        while (reached(d - 1)) d--
        while (!reached(d)) d++
        return d
    }
}
