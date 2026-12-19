package app.dashboard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandsTest {
    private val presets = listOf(RemotePreset("a", "昼"), RemotePreset("b", "夜"), RemotePreset("c", "夜更かし"), RemotePreset("d", "Study"))

    private fun p(s: String) = VoiceCommands.parse(s, presets)

    @Test fun `タイマー`() {
        assertEquals(VoiceAction.Timer(10), p("10分のタイマー"))
        assertEquals(VoiceAction.Timer(5), p("タイマーを5分"))
        assertEquals(VoiceAction.Timer(10), p("１０分 タイマー"))
        assertEquals(VoiceAction.Timer(120), p("タイマー 2時間"))
        assertEquals(VoiceAction.Timer(3), p("set a 3 minute timer"))
        assertEquals(VoiceAction.StopTimer, p("タイマーを止めて"))
        assertEquals(VoiceAction.StopTimer, p("stop the timer"))
        assertNull(p("タイマー"))
        assertNull(p("0分のタイマー"))
    }

    @Test fun `プライバシーモード`() {
        assertEquals(VoiceAction.Privacy(true), p("プライバシーモードをオン"))
        assertEquals(VoiceAction.Privacy(false), p("プライバシーモードをオフ"))
        assertEquals(VoiceAction.Privacy(false), p("プライバシーモード終了"))
        assertEquals(VoiceAction.Privacy(true), p("privacy mode on"))
        assertEquals(VoiceAction.Privacy(null), p("プライバシーモード"))
    }

    @Test fun `プリセットは名前で選び、長い名前を先に`() {
        assertEquals(VoiceAction.Preset("b"), p("夜にして"))
        assertEquals(VoiceAction.Preset("c"), p("夜更かしにして"))
        assertEquals(VoiceAction.Preset("a"), p("プリセットを昼に切り替えて"))
        assertEquals(VoiceAction.Preset("d"), p("switch to study"))
        assertNull(p("夜"))
    }

    @Test fun `全画面を開く・閉じる`() {
        assertEquals(VoiceAction.Open("RADAR"), p("雨雲を全画面で見せて"))
        assertEquals(VoiceAction.Open("RADAR"), p("雨雲レーダーを表示"))
        assertEquals(VoiceAction.Open("NEWS"), p("ニュースを開いて"))
        assertEquals(VoiceAction.Open("CAMERA"), p("open the camera"))
        assertEquals(VoiceAction.Close, p("閉じて"))
        assertEquals(VoiceAction.Close, p("go back"))
    }

    @Test fun `音楽の操作`() {
        assertEquals(VoiceAction.Spotify("next"), p("次の曲"))
        assertEquals(VoiceAction.Spotify("next"), p("next song"))
        assertEquals(VoiceAction.Spotify("previous"), p("前の曲に戻して"))
        assertEquals(VoiceAction.Spotify("pause"), p("一時停止"))
        assertEquals(VoiceAction.Spotify("play"), p("音楽を再生"))
    }

    @Test fun `読めない文は何もしない・候補は上から試す`() {
        assertNull(p("今日はいい天気ですね"))
        assertNull(p(""))
        assertEquals(VoiceAction.Spotify("next"), VoiceCommands.parseAny(listOf("えーと", "次の曲"), presets))
    }
}
