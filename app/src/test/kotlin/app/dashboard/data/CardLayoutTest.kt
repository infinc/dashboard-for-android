package app.dashboard.data

import app.dashboard.data.CardLayout.Card
import app.dashboard.data.CardLayout.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** カードの並べ方（画面・アプリの設定画面・Web の設定画面・保存の検査が同じ計算を使う）。 */
class CardLayoutTest {

    /** 横向き 1280x800dp のタブレット（4 行まで並ぶ）。 */
    private val tablet = CardLayout.Area(heightDp = 740, screenWidthDp = 1280, screenHeightDp = 800)

    @Test
    fun `pack fills each row to 24 columns in proportion`() {
        val rows = CardLayout.pack(listOf("a" to 8, "b" to 8))
        assertEquals(1, rows.size)
        assertEquals(24, rows[0].sumOf { it.second })
        assertEquals(listOf(12, 12), rows[0].map { it.second })
    }

    @Test
    fun `default cards fit in four rows on a landscape tablet`() {
        val fit = CardLayout.fit(DisplayConfig(), tablet)
        assertTrue(fit.fits)
        assertEquals(4, fit.maxRows)
    }

    @Test
    fun `positions skip columns taken by a card stretched from the row above`() {
        val rows = listOf(
            listOf(Tile(Card.CLOCK, 8, height = 2), Tile(Card.WEATHER, 16)),
            listOf(Tile(Card.TIMER, 8)),
        )
        val placed = CardLayout.positions(rows, 4)!!
        val timer = placed.first { it.card == Card.TIMER }
        assertEquals(1, timer.row)
        assertEquals(8, timer.col)
    }

    @Test
    fun `positions reject a row wider than 24 columns`() {
        assertNull(CardLayout.positions(listOf(listOf(Tile(Card.CLOCK, 20), Tile(Card.WEATHER, 8))), 4))
    }

    @Test
    fun `adding a card squeezes the others down to their minimum width`() {
        val before = DisplayConfig()
        val after = before.copy(showFlights = true)
        val adjusted = CardLayout.adjust(before, after, tablet)
        assertNull(adjusted.message)
        val rows = CardLayout.slots(adjusted.display)
        assertTrue(rows.flatten().any { it.card == Card.FLIGHTS })
        rows.forEach { row -> assertTrue(row.sumOf { it.span } <= CardLayout.COLUMNS) }
        rows.flatten().forEach { assertTrue("${it.card} is narrower than its minimum", it.span >= it.card.min) }
    }

    @Test
    fun `adding too many cards is refused with a reason`() {
        val before = DisplayConfig()
        val after = before.copy(
            showFlights = true, showShips = true, showGithub = true, showCrypto = true, showStocks = true,
            showCalendar = true, showTrain = true, showRadar = true, showPhotos = true,
        )
        val adjusted = CardLayout.adjust(before, after, tablet)
        assertNotNull(adjusted.message)
    }

    @Test
    fun `resize moves width to the right neighbour`() {
        val rows = listOf(listOf(Tile(Card.CLOCK, 12), Tile(Card.WEATHER, 12)))
        val next = CardLayout.resize(rows, 0, 0, 2)
        assertEquals(14, next[0][0].span)
        assertEquals(10, next[0][1].span)
    }

    @Test
    fun `resize never goes below the neighbour's minimum`() {
        val rows = listOf(listOf(Tile(Card.CLOCK, 16), Tile(Card.WEATHER, Card.WEATHER.min)))
        val next = CardLayout.resize(rows, 0, 0, 5)
        assertEquals(Card.WEATHER.min, next[0][1].span)
        assertEquals(24, next[0].sumOf { it.span })
    }

    @Test
    fun `move puts a card into another row`() {
        val rows = listOf(
            listOf(Tile(Card.CLOCK, 8), Tile(Card.WEATHER, 8)),
            listOf(Tile(Card.TIMER, 6)),
        )
        val next = CardLayout.move(rows, 0, 1, 1, 1)!!
        assertEquals(listOf(Card.CLOCK), next[0].map { it.card })
        assertEquals(listOf(Card.TIMER, Card.WEATHER), next[1].map { it.card })
    }

    @Test
    fun `remove leaves the gap empty`() {
        val rows = listOf(listOf(Tile(Card.CLOCK, 8), Tile(Card.WEATHER, 8)))
        val next = CardLayout.remove(rows, 0, 0)
        assertEquals(listOf(Card.WEATHER), next[0].map { it.card })
        assertEquals(8, next[0][0].span)
    }

    @Test
    fun `every card has a minimum no wider than its default width`() {
        Card.entries.forEach { assertTrue("${it.name}: min ${it.min} > span ${it.span}", it.min <= it.span) }
    }

    @Test
    fun `a saved row wider than 24 columns at minimum widths is wrapped instead of crashing`() {
        // 最小の幅の合計 28 列（Web の /api/settings からは送れてしまう）
        val d = DisplayConfig(
            showDeviceStats = true, showWeather = true, showDisaster = true, showHourly = true,
            cardLayout = listOf(listOf(
                CardSlot(Card.STATS.name, 7, 1), CardSlot(Card.WEATHER.name, 7, 1),
                CardSlot(Card.DISASTER.name, 7, 1), CardSlot(Card.HOURLY.name, 7, 1),
            )),
        )
        val grid = CardLayout.grid(d, tablet)
        assertTrue(grid.cards.all { it.col + it.span <= CardLayout.COLUMNS })
        assertTrue(grid.cards.map { it.card }.containsAll(listOf(Card.STATS, Card.WEATHER, Card.DISASTER, Card.HOURLY)))
    }

    @Test
    fun `wrapRow keeps an empty row and a row that already fits`() {
        assertEquals(listOf(emptyList<Tile>()), CardLayout.wrapRow(emptyList()))
        assertEquals(1, CardLayout.wrapRow(listOf(Tile(Card.CLOCK, 12), Tile(Card.WEATHER, 12))).size)
    }

    private val portrait = CardLayout.Area(heightDp = 1100, screenWidthDp = 800, screenHeightDp = 1280)

    @Test
    fun `portrait minimum width is 1_7 times and never above a half-width pair`() {
        assertEquals(Card.CLOCK.min, CardLayout.minSpan(Card.CLOCK, portrait = false))
        Card.entries.forEach { c ->
            val min = CardLayout.minSpan(c, portrait = true)
            assertEquals(minOf(24, (c.min * 170 + 99) / 100), min)
            assertTrue("${c.name} must fit in 12 columns", min <= 12)
        }
    }

    @Test
    fun `portrait uses its own layout and leaves the landscape one alone`() {
        // 時刻と天気だけを表示する
        val only = Card.entries.fold(DisplayConfig()) { d, c -> c.show(d, c == Card.CLOCK || c == Card.WEATHER) }
        val d = only.copy(
            cardLayout = listOf(listOf(CardSlot("CLOCK", 12, 1), CardSlot("WEATHER", 12, 1))),
            cardLayoutPortrait = listOf(listOf(CardSlot("CLOCK", 24, 1)), listOf(CardSlot("WEATHER", 24, 2))),
        )
        val portraitRows = CardLayout.rows(d, portrait)
        assertEquals(24, portraitRows[0].single { it.card == Card.CLOCK }.span)
        assertEquals(2, portraitRows[1].single { it.card == Card.WEATHER }.height)
        // 横向きはそのまま
        assertEquals(12, CardLayout.rows(d, tablet)[0].single { it.card == Card.CLOCK }.span)
    }

    @Test
    fun `portrait spans below the portrait minimum are raised`() {
        val d = DisplayConfig(cardLayoutPortrait = listOf(listOf(CardSlot("WEATHER", 7, 1))))
        val span = CardLayout.slots(d, portrait = true).single().single().span
        assertEquals(CardLayout.minSpan(Card.WEATHER, true), span)
    }

    @Test
    fun `showing a card puts it into the portrait layout too`() {
        val before = DisplayConfig(showTodo = false, cardLayoutPortrait = listOf(listOf(CardSlot("CLOCK", 24, 1))))
        val adjusted = CardLayout.adjust(before, before.copy(showTodo = true), tablet)
        val cards = adjusted.display.cardLayoutPortrait.flatten().map { it.card }
        assertTrue("TODO" in cards)
    }

    @Test
    fun `an empty portrait layout stays empty and arranges in two columns`() {
        val d = DisplayConfig()
        assertTrue(CardLayout.adjust(d, d.copy(showTodo = true), tablet).display.cardLayoutPortrait.isEmpty())
        val rows = CardLayout.editorRowsPortrait(d)
        assertTrue(rows.flatten().all { it.span == 12 || it.span == 24 })
    }
}
