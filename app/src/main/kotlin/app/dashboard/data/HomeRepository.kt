package app.dashboard.data

import android.util.Log
import app.dashboard.i18n.L
import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * スマートホームのカード。Nature Remo（クラウド API）と SwitchBot（API v1.1）から、温度・湿度・照度・人感・電力を読む。
 * 読むだけで、家電の操作はしない。カードを表示している間だけ、設定の間隔（既定 5 分）で取る。
 *
 * - Nature Remo: `GET /1/devices`（Remo 本体の温度・湿度・照度・人感）と `GET /1/appliances`（スマートメーターの瞬時電力）。
 *   30 回 / 5 分の制限があるので、1 回の更新で 2 回だけ使う。
 * - SwitchBot: `GET /v1.1/devices` の一覧から、値を持つ機器（温湿度計・プラグ・ハブ 2 など）だけ `GET /v1.1/devices/{id}/status`。
 *   1 日 10000 回の制限。リクエストごとに token・t・nonce・sign（HMAC-SHA256）を付ける。
 */
class HomeRepository(
    private val client: HttpClient,
    private val configStore: ConfigStore,
    private val now: () -> Long = System::currentTimeMillis,
) {

    @Volatile
    var state: HomeState = HomeState()
        private set

    private var lastAttemptAt = 0L
    private var lastKey: Any? = null
    private val lock = Mutex()

    fun active(): Boolean = configStore.get().home.let { it.remoToken.orBlankNull() != null || (it.switchbotToken.orBlankNull() != null && it.switchbotSecret.orBlankNull() != null) }

    suspend fun refreshIfDue(wanted: Boolean) {
        if (!wanted) return
        lock.withLock {
            val c = configStore.get().home
            val key = Triple(c.remoToken, c.switchbotToken, c.switchbotSecret)
            val interval = (if (state.lastError != null) RETRY_MS else c.intervalMin * 60_000L)
            if (key == lastKey && now() - lastAttemptAt < interval) return
            lastKey = key
            refresh(c)
        }
    }

    suspend fun refreshNow() {
        lock.withLock { refresh(configStore.get().home) }
    }

    private suspend fun refresh(c: HomeConfig) {
        lastAttemptAt = now()
        val remo = c.remoToken.orBlankNull()
        val sbToken = c.switchbotToken.orBlankNull()
        val sbSecret = c.switchbotSecret.orBlankNull()
        if (remo == null && (sbToken == null || sbSecret == null)) {
            state = HomeState()
            return
        }
        val devices = mutableListOf<HomeDevice>()
        val errors = mutableListOf<String>()
        if (remo != null) {
            try { devices += loadRemo(remo) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(TAG, "Nature Remo の取得に失敗", e)
                errors += "Nature Remo: " + describe(e)
            }
        }
        if (sbToken != null && sbSecret != null) {
            try { devices += loadSwitchBot(sbToken, sbSecret) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(TAG, "SwitchBot の取得に失敗", e)
                errors += "SwitchBot: " + describe(e)
            }
        }
        // 取れなかったサービスの機器は、前の値を残す（電力の推移も引き継ぐ）
        val previous = state.devices.associateBy { it.key }
        val failedServices = buildSet {
            if (errors.any { it.startsWith("Nature Remo") }) add("remo")
            if (errors.any { it.startsWith("SwitchBot") }) add("switchbot")
        }
        val merged = devices.map { d ->
            val before = previous[d.key]
            d.copy(powerHistory = history(before?.powerHistory.orEmpty(), d.powerW))
        } + state.devices.filter { it.service in failedServices }
        state = HomeState(
            devices = merged.sortedWith(compareBy({ it.service }, { it.name })),
            fetchedAt = if (errors.size < listOfNotNull(remo, sbToken).size || merged.isNotEmpty()) now() else state.fetchedAt,
            lastError = errors.joinToString(" / ").takeIf { it.isNotEmpty() },
        )
    }

    private fun history(before: List<Int>, value: Int?): List<Int> =
        if (value == null) before else (before + value).takeLast(HOME_HISTORY)

    private fun describe(e: Exception): String = when {
        e is HomeHttpException && (e.status == 401 || e.status == 403) -> L("トークンが正しくありません", "The token is not valid")
        e is HomeHttpException && e.status == 429 -> L("回数の上限に達しました。間隔を長くしてください", "Rate limit reached. Use a longer interval")
        e is HomeHttpException -> "HTTP ${e.status}"
        else -> e.message ?: e::class.java.simpleName
    }

    private class HomeHttpException(val status: Int) : Exception("HTTP $status")

    private suspend fun getJson(url: String, headers: Map<String, String>): JsonElement {
        val response: HttpResponse = client.get(url) {
            headers.forEach { (k, v) -> header(k, v) }
            expectSuccess = false
        }
        if (response.status != HttpStatusCode.OK) throw HomeHttpException(response.status.value)
        return Http.json.parseToJsonElement(response.bodyAsText())
    }

    // ------------------------------------------------------------ Nature Remo

    private suspend fun loadRemo(token: String): List<HomeDevice> {
        val headers = mapOf("Authorization" to "Bearer $token", "Accept" to "application/json")
        val out = mutableListOf<HomeDevice>()
        parseRemoDevices(getJson("$REMO/devices", headers)).let { out += it }
        parseRemoAppliances(getJson("$REMO/appliances", headers)).let { out += it }
        return out
    }

    // ------------------------------------------------------------ SwitchBot

    private suspend fun loadSwitchBot(token: String, secret: String): List<HomeDevice> {
        suspend fun call(path: String): JsonObject {
            val t = now().toString()
            val nonce = UUID.randomUUID().toString()
            val root = getJson(
                "$SWITCHBOT$path",
                mapOf("Authorization" to token, "t" to t, "nonce" to nonce, "sign" to sign(token, secret, t, nonce), "Content-Type" to "application/json; charset=utf8"),
            ).jsonObject
            // HTTP 200 でも statusCode が 100 以外ならエラー（トークンの誤りは 401 だが、制限などはここに入る）
            val code = root["statusCode"]?.jsonPrimitive?.intOrNull
            if (code != null && code != 100) throw HomeHttpException(code)
            return root["body"]?.jsonObject ?: JsonObject(emptyMap())
        }
        val list = call("/devices")["deviceList"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }
        return list.mapNotNull { dev ->
            val id = dev["deviceId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val type = dev["deviceType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (type !in SWITCHBOT_SENSORS) return@mapNotNull null
            val name = dev["deviceName"]?.jsonPrimitive?.contentOrNull ?: type
            val status = try { call("/devices/$id/status") } catch (e: CancellationException) { throw e } catch (e: HomeHttpException) {
                if (e.status == 401 || e.status == 403 || e.status == 429 || e.status == 190) throw e
                return@mapNotNull null
            }
            parseSwitchBotStatus(id, name, type, status)
        }
    }

    companion object {
        private const val TAG = "HomeRepository"
        private const val REMO = "https://api.nature.global/1"
        private const val SWITCHBOT = "https://api.switch-bot.com/v1.1"
        private const val RETRY_MS = 2 * 60_000L
        private const val MOTION_WINDOW_MS = 15 * 60_000L

        /** 値を読む SwitchBot の機器（deviceType）。リモコンや照明などの操作系は読まない（通信の回数の節約）。 */
        val SWITCHBOT_SENSORS = setOf(
            "Meter", "MeterPlus", "WoIOSensor", "Hub 2", "MeterPro", "MeterPro(CO2)",
            "Plug Mini (US)", "Plug Mini (JP)", "Plug", "Motion Sensor", "Contact Sensor", "Presence Sensor",
        )

        private fun String?.orBlankNull() = this?.trim()?.takeIf { it.isNotEmpty() }

        /**
         * SwitchBot API v1.1 の署名。`Base64(HMAC-SHA256(secret, token + t + nonce))`。
         * [t] はミリ秒のタイムスタンプ、[nonce] はリクエストごとの UUID。
         */
        fun sign(token: String, secret: String, t: String, nonce: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            return Base64.getEncoder().encodeToString(mac.doFinal((token + t + nonce).toByteArray(Charsets.UTF_8)))
        }

        private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
        private fun JsonElement?.num(): Double? = this?.jsonPrimitive?.doubleOrNull

        /** Remo 本体（`/1/devices`）。`newest_events` の te（温度）・hu（湿度）・il（照度）・mo（人感）。 */
        fun parseRemoDevices(root: JsonElement, nowMs: Long = System.currentTimeMillis()): List<HomeDevice> = (root as? JsonArray).orEmpty().mapNotNull { e ->
            val d = e.obj() ?: return@mapNotNull null
            val id = d["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val ev = d["newest_events"].obj()
            fun v(k: String) = ev?.get(k).obj()?.get("val").num()
            HomeDevice(
                service = "remo", id = id,
                name = d["name"]?.jsonPrimitive?.contentOrNull ?: "Remo",
                kind = "Nature Remo",
                temperature = v("te"),
                humidity = v("hu")?.toInt(),
                illuminance = v("il"),
                // 直近 15 分以内に動きを見たか
                motion = ev?.get("mo").obj()?.get("created_at")?.jsonPrimitive?.contentOrNull
                    ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                    ?.let { nowMs - it in 0..MOTION_WINDOW_MS },
            )
        }

        /** スマートメーター（`/1/appliances` の `EL_SMART_METER`）。瞬時電力は epc 231（measured_instantaneous、W）。 */
        fun parseRemoAppliances(root: JsonElement): List<HomeDevice> = (root as? JsonArray).orEmpty().mapNotNull { e ->
            val a = e.obj() ?: return@mapNotNull null
            if (a["type"]?.jsonPrimitive?.contentOrNull != "EL_SMART_METER") return@mapNotNull null
            val id = a["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val props = a["smart_meter"].obj()?.get("echonetlite_properties")?.jsonArray.orEmpty().mapNotNull { it.obj() }
            val power = props.firstOrNull { it["epc"]?.jsonPrimitive?.intOrNull == 231 }?.get("val")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            HomeDevice(
                service = "remo", id = id,
                name = a["nickname"]?.jsonPrimitive?.contentOrNull ?: L("スマートメーター", "Smart meter"),
                kind = L("スマートメーター", "Smart meter"),
                powerW = power?.toInt(),
            )
        }

        /** SwitchBot の機器の status（`body`）。持っていない値は null。 */
        fun parseSwitchBotStatus(id: String, name: String, type: String, body: JsonObject): HomeDevice {
            val plug = type.startsWith("Plug")
            return HomeDevice(
                service = "switchbot", id = id, name = name,
                kind = when {
                    plug -> L("プラグ", "Plug")
                    type.contains("Sensor") && type != "WoIOSensor" -> L("センサー", "Sensor")
                    else -> L("温湿度計", "Thermo-hygrometer")
                },
                temperature = body["temperature"].num(),
                humidity = body["humidity"].num()?.toInt(),
                illuminance = body["lightLevel"].num(),
                // 人感・開閉・在室のセンサー（moveDetected / detected）
                motion = (body["moveDetected"] ?: body["detected"])?.jsonPrimitive?.booleanOrNull,
                // プラグミニは weight が消費電力（W）
                powerW = if (plug) body["weight"].num()?.toInt() else null,
                battery = body["battery"].num()?.toInt(),
            )
        }
    }
}
