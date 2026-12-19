package app.dashboard.server

import app.dashboard.data.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Webhook（`POST /api/hook/{name}`）の純粋な部分。本文の読み取りと、通知の文の組み立て。
 * テンプレートの差し込み（`{value1}`）は正規表現を使わずに 1 文字ずつ読む（`{` `}` のエスケープの落とし穴を避ける）。
 */
object HookRouter {
    /** 受ける本文の上限。 */
    const val MAX_BODY = 8 * 1024

    /** 受けた本文。[fields] は JSON の最上段の文字・数・真偽（`{"value1": "…"}`）、[raw] は本文そのまま。 */
    class Input(val raw: String, val fields: Map<String, String>)

    fun parse(contentType: String?, raw: String): Input {
        val text = raw.trim()
        val fields = LinkedHashMap<String, String>()
        val looksJson = contentType.orEmpty().contains("json", ignoreCase = true) || text.startsWith("{")
        if (looksJson) {
            val obj = runCatching { Http.json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            if (obj != null) {
                for ((k, v) in obj) {
                    when (v) {
                        is JsonPrimitive -> fields[k] = v.content
                        is JsonArray, is JsonObject -> Unit
                    }
                }
            }
        }
        // 本文そのものも { body } で使える（JSON でないときの文字、JSON のときはその文）
        fields.putIfAbsent("body", text)
        return Input(text, fields)
    }

    /** `{名前}` を [fields] の値に置き換える。無い名前は空に。閉じていない `{` はそのまま。長さは [maxLength] まで。 */
    fun expand(template: String, fields: Map<String, String>, maxLength: Int = NotifyGate.MAX_TEXT): String {
        val out = StringBuilder()
        var i = 0
        while (i < template.length && out.length < maxLength) {
            val c = template[i]
            if (c == '{') {
                val end = template.indexOf('}', i + 1)
                if (end > i) {
                    val key = template.substring(i + 1, end)
                    if (key.isNotEmpty() && key.length <= 40 && key.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }) {
                        out.append(fields[key].orEmpty())
                        i = end + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString().take(maxLength).trim()
    }

    /** 通知の文。テンプレートがあればそれ、無ければ text・message・value1・本文の順で最初の空でないもの。 */
    fun notifyText(template: String, input: Input): String {
        if (template.isNotBlank()) return expand(template, input.fields)
        for (k in listOf("text", "message", "value1", "body")) {
            val v = input.fields[k]?.trim().orEmpty()
            if (v.isNotEmpty()) return v.take(NotifyGate.MAX_TEXT)
        }
        return ""
    }

    /** 通知の見出し。設定の見出し → 受けた `title` → null（呼び出し側が「お知らせ」にする）。 */
    fun notifyTitle(configured: String, input: Input): String? =
        configured.trim().ifEmpty { input.fields["title"]?.trim().orEmpty() }.take(NotifyGate.MAX_TITLE).ifEmpty { null }

    /** 呼び出しの token（クエリ）→ Authorization の形に。ヘッダーがあればヘッダーを優先する。 */
    fun authHeader(header: String?, queryToken: String?): String? =
        header?.takeIf { it.isNotBlank() } ?: queryToken?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
}
