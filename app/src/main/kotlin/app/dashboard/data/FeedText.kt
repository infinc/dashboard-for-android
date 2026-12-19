package app.dashboard.data

/**
 * RSS / Atom の本文（description・summary・content）を、画面に出せる短い文にする。
 * HTML のタグと実体参照を落とし、空白をまとめ、[MAX] 字で切る。
 * 正規表現の `{}` `[]` は文字クラスの中も必ずエスケープする（Android の ICU はエスケープしない `}` や `[^]]` を構文エラーにする）。
 */
object FeedText {
    const val MAX = 200

    private val SCRIPT_STYLE = Regex("(?is)<(script|style)\\b.*?</\\1\\s*>")
    private val BREAKS = Regex("(?i)<\\s*(br|/p|/div|/li|/h[1-6])\\b[^>]*>")
    private val TAGS = Regex("<[^>]*>")
    private val SPACES = Regex("[\\s\\u00A0\\u3000]+")
    private val ENTITY = Regex("&(#x?[0-9A-Fa-f]{1,6}|[A-Za-z]{2,8});")

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»", "copy" to "©",
    )

    fun clean(html: String?, max: Int = MAX): String? {
        if (html.isNullOrBlank()) return null
        var t = html.take(20_000)
        t = SCRIPT_STYLE.replace(t, " ")
        t = BREAKS.replace(t, " ")
        t = TAGS.replace(t, " ")
        t = ENTITY.replace(t) { m ->
            val v = m.groupValues[1]
            when {
                v.startsWith("#x") || v.startsWith("#X") -> v.drop(2).toIntOrNull(16)?.let(::codePoint)
                v.startsWith("#") -> v.drop(1).toIntOrNull()?.let(::codePoint)
                else -> NAMED[v.lowercase()]
            } ?: m.value
        }
        // 実体参照のあとに現れたタグ（&lt;p&gt; が二重に包まれたフィード）も落とす
        t = TAGS.replace(t, " ")
        t = SPACES.replace(t, " ").trim()
        if (t.isEmpty()) return null
        return if (t.length > max) t.take(max - 1).trimEnd() + "…" else t
    }

    private fun codePoint(cp: Int): String? =
        if (cp in 1..0x10FFFF && cp !in 0xD800..0xDFFF) String(Character.toChars(cp)) else null

    /** 記事のリンク。https:// と http:// だけ（javascript: などは使わない）。 */
    fun safeLink(url: String?): String? =
        url?.trim()?.takeIf { it.length <= 2000 && (it.startsWith("https://", true) || it.startsWith("http://", true)) }
}
