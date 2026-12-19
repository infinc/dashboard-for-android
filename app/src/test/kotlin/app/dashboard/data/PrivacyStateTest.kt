package app.dashboard.data

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivacyStateTest {
    private fun auto(from: String, to: String) = PrivacyAuto(scheduleFrom = from, scheduleTo = to)

    @Test
    fun `時間帯の中かどうか`() {
        val a = auto("08:30", "18:00")
        assertEquals(true, PrivacyState.inWindow(a, LocalTime.of(9, 0)))
        assertEquals(false, PrivacyState.inWindow(a, LocalTime.of(18, 0)))
        assertEquals(false, PrivacyState.inWindow(a, LocalTime.of(8, 29)))
    }

    @Test
    fun `夜をまたぐ時間帯`() {
        val a = auto("22:00", "06:00")
        assertEquals(true, PrivacyState.inWindow(a, LocalTime.of(23, 30)))
        assertEquals(true, PrivacyState.inWindow(a, LocalTime.of(5, 59)))
        assertEquals(false, PrivacyState.inWindow(a, LocalTime.of(12, 0)))
    }

    @Test
    fun `決めていない・不正・同じ時刻は使わない`() {
        assertNull(PrivacyState.inWindow(auto("", ""), LocalTime.NOON))
        assertNull(PrivacyState.inWindow(auto("25:00", "06:00"), LocalTime.NOON))
        assertNull(PrivacyState.inWindow(auto("08:00", "08:00"), LocalTime.NOON))
    }

    @Test
    fun `時刻の読み取り`() {
        assertEquals(LocalTime.of(8, 5), PrivacyState.parseTime(" 8:05 "))
        assertNull(PrivacyState.parseTime("8"))
        assertNull(PrivacyState.parseTime("12:60"))
    }
}
