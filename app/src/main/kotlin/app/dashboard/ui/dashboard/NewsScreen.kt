package app.dashboard.ui.dashboard

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.dashboard.data.FeedConfig
import app.dashboard.data.FeedItem
import app.dashboard.i18n.L
import app.dashboard.ui.settings.ActionButton
import app.dashboard.ui.theme.LocalAccent
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu
import kotlinx.coroutines.delay

/**
 * ニュースの全画面リーダー（ニュースカードの全画面ボタン、見出しを押すとその記事から）。
 * 大きな見出しと要約、左右のスワイプ・矢印で前後、[FeedConfig.autoPageSec] ごとの自動めくり、広い画面では右に見出しの一覧。
 * 「暗くしない」と焼き付き防止（全画面のずらし）は他の全画面と同じ扱い。
 */
@Composable
fun NewsScreen(
    items: List<FeedItem>,
    config: FeedConfig,
    startIndex: Int,
    keepAwake: Boolean,
    onKeepAwake: (Boolean) -> Unit,
    onOpenLink: (String) -> Unit,
    onBack: () -> Unit,
) {
    var index by mutableIntStateOf(startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    // 手でめくったら自動めくりの待ち時間を数え直す
    var manual by mutableIntStateOf(0)
    val count = items.size
    if (count > 0 && index >= count) index = count - 1
    fun go(delta: Int) {
        if (count == 0) return
        index = (index + delta).mod(count)
        manual++
    }
    LaunchedEffect(manual, config.autoPageSec, count) {
        if (config.autoPageSec <= 0 || count < 2) return@LaunchedEffect
        delay(config.autoPageSec * 1000L)
        index = (index + 1).mod(count)
        manual++
    }

    FullscreenFrame(Wd.Bg, keepAwake, onKeepAwake, onBack, backTint = Wd.Text) { _, _ ->
        if (count == 0) {
            Text(L("記事がありません", "No articles"), color = Wd.Text3, fontSize = 18.tu, modifier = Modifier.align(Alignment.Center))
            return@FullscreenFrame
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = 76.dp, bottom = 24.dp, start = 28.dp, end = 28.dp)) {
            val wide = maxWidth >= 860.dp
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .pointerInput(count) {
                            var total = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = { if (total > 90f) go(-1) else if (total < -90f) go(1) },
                            ) { _, dx -> total += dx }
                        },
                ) {
                    Crossfade(index, Modifier.weight(1f).fillMaxWidth(), animationSpec = tween(350), label = "news") { i ->
                        Article(items.getOrNull(i), config.showSummary)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NavButton("‹", L("前の記事", "Previous")) { go(-1) }
                        Text("${index + 1} / $count", color = Wd.Text2, fontSize = 14.tu)
                        NavButton("›", L("次の記事", "Next")) { go(1) }
                        Spacer(Modifier.weight(1f))
                        items.getOrNull(index)?.link?.let { link ->
                            ActionButton(L("記事を開く", "Open article"), { onOpenLink(link) }, primary = true)
                        }
                    }
                }
                if (wide) {
                    val listState = rememberLazyListState()
                    LaunchedEffect(index) { listState.animateScrollToItem((index - 2).coerceAtLeast(0)) }
                    LazyColumn(Modifier.width(320.dp).fillMaxHeight(), listState) {
                        itemsIndexed(items) { i, it ->
                            val on = i == index
                            Text(
                                it.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.5f.tu, lineHeight = 1.4.em,
                                color = if (on) Wd.Text else Wd.Text3, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .background(if (on) LocalAccent.current.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { index = i; manual++ }.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Article(item: FeedItem?, showSummary: Boolean) {
    if (item == null) return
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        if (!item.source.isNullOrBlank()) {
            Text(item.source, color = LocalAccent.current, fontSize = 15.tu, modifier = Modifier.padding(bottom = 10.dp))
        }
        Text(item.title, color = Wd.Text, fontSize = 34.tu, lineHeight = 1.35.em, fontWeight = FontWeight.SemiBold, maxLines = 5, overflow = TextOverflow.Ellipsis)
        if (showSummary && !item.summary.isNullOrBlank()) {
            Spacer(Modifier.height(18.dp))
            Text(item.summary, color = Wd.Text2, fontSize = 20.tu, lineHeight = 1.6.em, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NavButton(label: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(Wd.Surface2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Wd.Text, fontSize = 24.tu)
    }
}

private fun Modifier.size(s: androidx.compose.ui.unit.Dp): Modifier = this.then(Modifier.width(s).height(s))
