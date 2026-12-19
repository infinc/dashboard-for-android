package app.dashboard.data

import kotlinx.serialization.Serializable

/**
 * 名前つきの Webhook の受け口（`POST /api/hook/{name}`）。Home Assistant の `rest_command`・iPhone のショートカット・
 * cron・IFTTT 形式（`value1` `value2` `value3` の JSON）などから、通知・自作カードの値・プリセットの切り替え・プライバシーモードを動かす。
 * 受けるだけで、こちらから外へ送ることはしない。
 *
 * 口ごとに別のトークン（`Authorization: Bearer …`）。通知・自作カードに出す口は常に使える。
 * プリセットとプライバシーモードを動かす口は、[HooksConfig.allowControl] を入れたときだけ動く。
 */
@Serializable
data class HookDef(
    val name: String,
    val token: String? = null,
    /** [HOOK_ACTIONS] のどれか。 */
    val action: String = "notify",
    /** widget なら w1〜w4、preset ならプリセットの id、privacy なら on / off / toggle。 */
    val target: String = "",
    /** 通知の文（`{value1}` `{message}` のように、受けた JSON の項目を差し込める）。空なら text・message・value1・本文の順で最初のもの。 */
    val template: String = "",
    /** 通知の見出し。空なら受けた JSON の `title`、それも無ければ「お知らせ」。 */
    val title: String = "",
)

@Serializable
data class HooksConfig(
    /** プリセット・プライバシーモードを動かせる口を許す。既定はオフ（通知と自作カードの値だけ）。 */
    val allowControl: Boolean = false,
    val items: List<HookDef> = emptyList(),
)

val HOOK_ACTIONS = listOf("notify", "widget", "preset", "privacy")
val HOOK_CONTROL_ACTIONS = setOf("preset", "privacy")
const val MAX_HOOKS = 8

/** 設定の画面に出す口の一覧（トークンを含む。認証済みの画面だけが読む）。 */
@Serializable
data class HooksInfo(
    val allowControl: Boolean,
    val items: List<HookDef>,
    /** 他の端末から送るときの URL の前半（`…/api/hook/`）。LAN 公開が無効、または Wi-Fi の IP が取れないときは null。 */
    val lanUrl: String?,
    val lanEnabled: Boolean,
)

@Serializable
data class HookPatchItem(
    val name: String,
    val action: String = "notify",
    val target: String = "",
    val template: String = "",
    val title: String = "",
    /** トークンを作り直す（新しい名前の口は常に新しく作る）。 */
    val regenerate: Boolean = false,
)

/** [items] を渡すと口の一覧をそっくり入れ替える（同じ名前の口はトークンを引き継ぐ）。 */
@Serializable
data class HooksPatch(val allowControl: Boolean? = null, val items: List<HookPatchItem>? = null)

object HookSanitize {
    val NAME = Regex("[a-z0-9][a-z0-9-]{0,31}")

    fun isValidName(name: String) = NAME.matches(name)

    fun def(d: HookDef): HookDef? {
        val name = d.name.trim().lowercase()
        if (!isValidName(name)) return null
        val action = d.action.takeIf { it in HOOK_ACTIONS } ?: "notify"
        val target = d.target.trim().take(40).let { t ->
            when (action) {
                "widget" -> t.takeIf { it in WIDGET_IDS } ?: "w1"
                "privacy" -> t.takeIf { it == "on" || it == "off" } ?: "toggle"
                "preset" -> t
                else -> ""
            }
        }
        return d.copy(
            name = name,
            token = d.token?.takeIf { it.isNotBlank() },
            action = action,
            target = target,
            template = d.template.take(200),
            title = d.title.trim().take(40),
        )
    }

    fun config(h: HooksConfig): HooksConfig = h.copy(
        items = h.items.mapNotNull(::def).distinctBy { it.name }.take(MAX_HOOKS),
    )

    /** [patch] を当てる。トークンは名前で引き継ぎ、無ければ [newToken] で作る。 */
    fun patch(current: HooksConfig, patch: HooksPatch, newToken: () -> String): HooksConfig {
        val items = patch.items?.let { list ->
            list.mapNotNull { p ->
                val before = current.items.firstOrNull { it.name == p.name.trim().lowercase() }
                val token = if (p.regenerate || before?.token == null) newToken() else before.token
                def(HookDef(p.name, token, p.action, p.target, p.template, p.title))
            }
        } ?: current.items
        return config(HooksConfig(patch.allowControl ?: current.allowControl, items))
    }
}
