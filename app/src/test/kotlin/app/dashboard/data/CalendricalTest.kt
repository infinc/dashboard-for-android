package app.dashboard.data

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendricalTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()
    private fun noonMs(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(12, 0).toInstant(ZoneOffset.ofHours(9)).toEpochMilli()

    @Test fun lunarNewYear() {
        // 旧正月（旧暦 1 月 1 日）
        for ((y, m, d) in listOf(Triple(2023, 1, 22), Triple(2024, 2, 10), Triple(2025, 1, 29), Triple(2026, 2, 17))) {
            val o = Calendrical.oldDate(day(y, m, d))
            assertEquals("$y-$m-$d", 1, o.month)
            assertEquals("$y-$m-$d", 1, o.day)
            assertFalse(o.leap)
        }
        // 前の日は 12 月の末
        val eve = Calendrical.oldDate(day(2025, 1, 28))
        assertEquals(12, eve.month)
    }

    @Test fun leapMonths() {
        // 2023 年は閏 2 月（3/22〜4/19）、2025 年は閏 6 月（7/25〜8/22）
        val a = Calendrical.oldDate(day(2023, 3, 22))
        assertTrue(a.leap); assertEquals(2, a.month); assertEquals(1, a.day)
        val b = Calendrical.oldDate(day(2025, 7, 25))
        assertTrue(b.leap); assertEquals(6, b.month); assertEquals(1, b.day)
        assertFalse(Calendrical.oldDate(day(2025, 8, 23)).leap)
        assertEquals(7, Calendrical.oldDate(day(2025, 8, 23)).month)
    }

    @Test fun rokuyo() {
        // 旧正月 1/1 は先勝、2025-01-29 は先勝
        app.dashboard.i18n.Lang.current = "ja"
        assertEquals("先勝", Calendrical.info(noonMs(2025, 1, 29)).rokuyo.name)
        // 2026-12-19 は旧暦 11/10（冬至前）。(11+10) % 6 = 3 → 友引
        val i = Calendrical.info(noonMs(2026, 12, 19))
        assertEquals(Math.floorMod(i.old.month + i.old.day, 6), i.rokuyo.index)
    }

    @Test fun solarTerms() {
        app.dashboard.i18n.Lang.current = "ja"
        // 立春 2025-02-03、夏至 2025-06-21、冬至 2026-12-22
        assertEquals("立春", Calendrical.info(noonMs(2025, 2, 3)).term.name)
        assertEquals(0, Calendrical.info(noonMs(2025, 2, 3)).daysSinceTerm)
        assertEquals("立春", Calendrical.info(noonMs(2025, 2, 10)).term.name)
        assertEquals("夏至", Calendrical.info(noonMs(2025, 6, 21)).term.name)
        assertEquals("冬至", Calendrical.info(noonMs(2026, 12, 22)).term.name)
        val i = Calendrical.info(noonMs(2026, 12, 19))
        assertEquals("大雪", i.term.name)
        assertEquals("冬至", i.next.name)
        assertEquals(3, i.daysToNext)
    }
}
