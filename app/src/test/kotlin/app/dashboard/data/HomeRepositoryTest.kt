package app.dashboard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRepositoryTest {

    private val json = Http.json

    @Test
    fun `switchbot signature matches HMAC-SHA256 base64`() {
        // python: base64(hmac_sha256(b"secretKEY", b"tokenABC" + b"1700000000000" + b"nonce-1"))
        assertEquals(
            "IGPJBxBU6KtP76l5RVRp4LjY+EV0eSI3H0TaXUjwQQg=",
            HomeRepository.sign("tokenABC", "secretKEY", "1700000000000", "nonce-1"),
        )
    }

    @Test
    fun `remo device events become temperature humidity light and recent motion`() {
        val now = java.time.Instant.parse("2026-05-01T10:10:00Z").toEpochMilli()
        val root = json.parseToJsonElement(
            """[{"id":"r1","name":"リビング","newest_events":{
                "te":{"val":23.4,"created_at":"2026-05-01T10:00:00Z"},
                "hu":{"val":48,"created_at":"2026-05-01T10:00:00Z"},
                "il":{"val":120.5,"created_at":"2026-05-01T10:00:00Z"},
                "mo":{"val":1,"created_at":"2026-05-01T10:05:00Z"}}},
               {"id":"r2","name":"寝室","newest_events":{"te":{"val":20.0},"mo":{"val":1,"created_at":"2026-05-01T08:00:00Z"}}}]""",
        )
        val d = HomeRepository.parseRemoDevices(root, now)
        assertEquals(2, d.size)
        assertEquals("remo:r1", d[0].key)
        assertEquals(23.4, d[0].temperature!!, 0.001)
        assertEquals(48, d[0].humidity)
        assertEquals(120.5, d[0].illuminance!!, 0.001)
        assertTrue(d[0].motion == true)
        assertFalse(d[1].motion == true)
        assertNull(d[1].humidity)
    }

    @Test
    fun `remo smart meter gives instantaneous power from epc 231`() {
        val root = json.parseToJsonElement(
            """[{"id":"a1","type":"AC","nickname":"エアコン"},
               {"id":"m1","type":"EL_SMART_METER","nickname":"メーター","smart_meter":{"echonetlite_properties":[
                 {"epc":224,"val":"123456"},{"epc":231,"val":"540"}]}}]""",
        )
        val d = HomeRepository.parseRemoAppliances(root)
        assertEquals(1, d.size)
        assertEquals(540, d[0].powerW)
    }

    @Test
    fun `switchbot status reads meter and plug values`() {
        val meter = HomeRepository.parseSwitchBotStatus(
            "A", "寝室", "Meter",
            json.parseToJsonElement("""{"temperature":21.8,"humidity":52,"battery":87}""") as kotlinx.serialization.json.JsonObject,
        )
        assertEquals(21.8, meter.temperature!!, 0.001)
        assertEquals(52, meter.humidity)
        assertEquals(87, meter.battery)
        assertNull(meter.powerW)
        val plug = HomeRepository.parseSwitchBotStatus(
            "B", "プラグ", "Plug Mini (JP)",
            json.parseToJsonElement("""{"power":"on","weight":38.0,"voltage":100}""") as kotlinx.serialization.json.JsonObject,
        )
        assertEquals(38, plug.powerW)
        assertNull(plug.temperature)
    }
}
