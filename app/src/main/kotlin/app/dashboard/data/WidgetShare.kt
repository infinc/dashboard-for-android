package app.dashboard.data

import app.dashboard.i18n.L
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 自作カードの共有（書き出し・取り込み）。カードの「作り方」だけを JSON の 1 つの文にして渡し合う。
 *
 * 書き出さないもの: ヘッダー（名前・値）、外から送るトークン、監視する先（自分の機器の URL が並ぶ）、知らせる音。
 * URL の `?` 以降（API キーや地点が入りがち）も落とす。取り込みは必ず [WidgetSanitize.def] を通す。
 */
object WidgetShare {
    const val FORMAT = "dashboard-widget"
    const val VERSION = 1
    /** 取り込む文の長さの上限（巨大な貼り付けで固まらないように）。 */
    const val MAX_CHARS = 8000

    @Serializable
    data class Exported(val text: String, val urlTrimmed: Boolean)

    private val pretty = kotlinx.serialization.json.Json { prettyPrint = true }

    class ShareException(message: String) : Exception(message)

    /** [def] を共有用の JSON にする。 */
    fun export(def: WidgetDef): Exported {
        val clean = WidgetSanitize.def(def)
        val queryAt = clean.url.indexOf('?').let { if (it >= 0) it else clean.url.indexOf('#') }
        val url = if (queryAt >= 0) clean.url.substring(0, queryAt) else clean.url
        val json = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("title", clean.title)
            put("source", clean.source)
            put("style", clean.style)
            put("url", url)
            put("path", clean.path)
            put("labelKey", clean.labelKey)
            put("valueKey", clean.valueKey)
            put("unitPath", clean.unitPath)
            put("unit", clean.unit)
            put("decimals", clean.decimals)
            put("scale", clean.scale)
            put("min", clean.min)
            put("max", clean.max)
            clean.warnAt?.let { put("warnAt", it) }
            clean.alertAt?.let { put("alertAt", it) }
            put("below", clean.below)
            put("intervalMin", clean.intervalMin)
        }
        return Exported(pretty.encodeToString(JsonObject.serializer(), json), queryAt >= 0)
    }

    /**
     * 共有の JSON を、[id] のカードの設定にする。読めない・新しすぎる・別の物は [ShareException]。
     * 中継（relay）は応答の指示で別のサーバーへ送る作りなので、受け取った設定としては取り込まない。
     */
    fun import(text: String, id: String): WidgetDef {
        val raw = text.trim()
        if (raw.isEmpty()) throw ShareException(L("貼り付けた文が空です", "The pasted text is empty"))
        if (raw.length > MAX_CHARS) throw ShareException(L("長すぎます（$MAX_CHARS 文字まで）", "Too long (up to $MAX_CHARS characters)"))
        val obj = try {
            Http.json.parseToJsonElement(raw) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: throw ShareException(L("JSON として読めません", "Not valid JSON"))
        if (obj.str("format") != FORMAT) throw ShareException(L("自作カードの共有の形ではありません", "Not a shared custom card"))
        val version = obj["version"]?.jsonPrimitive?.intOrNull ?: 0
        if (version < 1) throw ShareException(L("版が読めません", "Unreadable version"))
        if (version > VERSION) throw ShareException(L("新しい版の書き方です。アプリを更新してください", "Made by a newer version. Update the app"))
        val source = obj.str("source").ifEmpty { "http" }
        if (source == "relay") {
            throw ShareException(L("「中継」は取り込めません（別のサーバーへ送る設定のため、自分で作ってください）", "Relay cards can't be imported (they send data to another server). Make it yourself"))
        }
        val url = obj.str("url")
        if (url.isNotEmpty() && !url.startsWith("https://", true) && !url.startsWith("http://", true)) {
            throw ShareException(L("URL は http:// か https:// で始まる必要があります", "The URL must start with http:// or https://"))
        }
        val d = WidgetDef(
            id = id,
            title = obj.str("title"),
            source = source,
            style = obj.str("style").ifEmpty { "number" },
            url = url,
            path = obj.str("path"),
            labelKey = obj.str("labelKey"),
            valueKey = obj.str("valueKey"),
            unitPath = obj.str("unitPath"),
            unit = obj.str("unit"),
            decimals = obj.int("decimals") ?: -1,
            scale = obj.num("scale") ?: 1.0,
            min = obj.num("min") ?: 0.0,
            max = obj.num("max") ?: 100.0,
            warnAt = obj.num("warnAt"),
            alertAt = obj.num("alertAt"),
            below = obj["below"]?.jsonPrimitive?.booleanOrNull ?: false,
            intervalMin = obj.int("intervalMin") ?: 5,
        )
        // 監視は「監視する先」が要るのに共有しないので取り込めない
        if (source == "monitor") throw ShareException(L("死活監視は取り込めません（監視する先は自分の機器なので共有しません）", "Monitor cards can't be imported (the targets are yours alone)"))
        return WidgetSanitize.def(d)
    }

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
}

@Serializable
data class WidgetExportRequest(val def: WidgetDef)

@Serializable
data class WidgetImportRequest(val text: String, val id: String)

@Serializable
data class WidgetImportResult(val def: WidgetDef)
