package app.dashboard.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.dashboard.data.Calendrical
import app.dashboard.data.Quotes
import app.dashboard.i18n.L
import app.dashboard.ui.common.WdCard
import app.dashboard.ui.theme.LocalAccent
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu
import app.dashboard.ui.theme.vhText

/** 六曜・旧暦・二十四節気のカード（通信しない）。日付が変わったときだけ計算し直す。 */
@Composable
fun LoreCard(now: Long, modifier: Modifier) {
    val day = Calendrical.dayOf(now)
    val lang = app.dashboard.i18n.Lang.current
    val info = remember(day, lang) { Calendrical.info(now) }
    val accent = LocalAccent.current
    WdCard(L("六曜・旧暦", "Rokuyō & lunar"), modifier, note = info.old.text) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(info.rokuyo.name, color = accent, fontSize = vhText(4.6f, 24f, 40f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(info.rokuyo.note, color = Wd.Text3, fontSize = 11.5f.tu, lineHeight = 1.4.em, maxLines = 3)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(L("二十四節気", "Solar term"), color = Wd.Text3, fontSize = 10.5f.tu)
                val since = info.daysSinceTerm
                Text(
                    if (since == 0) L("今日は${info.term.name}", "Today: ${info.term.name}") else info.term.name,
                    fontSize = vhText(2.8f, 16f, 24f), fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                Text(
                    L("次は${info.next.name}（あと${info.daysToNext}日）", "Next: ${info.next.name} (in ${info.daysToNext} d)"),
                    color = Wd.Text2, fontSize = 12.5f.tu, lineHeight = 1.4.em, maxLines = 2,
                )
            }
        }
    }
}

/** 今日の一句・名言のカード（同梱の 100 句から日替わり）。 */
@Composable
fun QuoteCard(now: Long, modifier: Modifier) {
    val day = Calendrical.dayOf(now)
    val lang = app.dashboard.i18n.Lang.current
    val q = remember(day, lang) { Quotes.forDay(day) }
    WdCard(L("今日の一句・名言", "Quote of the day"), modifier, note = L("日替わり", "Daily")) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.CenterStart) {
                val long = q.text.length > (if (app.dashboard.i18n.Lang.en) 70 else 28)
                Text(
                    q.text,
                    fontSize = if (long) vhText(2.4f, 14f, 21f) else vhText(3.2f, 18f, 28f),
                    fontWeight = FontWeight.Medium,
                    lineHeight = 1.45.em,
                )
            }
            Text(
                "— ${q.author}",
                color = Wd.Text3, fontSize = 12.tu, textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp), maxLines = 1,
            )
        }
    }
}
