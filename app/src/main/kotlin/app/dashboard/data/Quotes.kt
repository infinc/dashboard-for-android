package app.dashboard.data

import app.dashboard.i18n.Lang

/**
 * 今日の一句・名言。1 日に 1 つ、日付で順に出す（通信しない）。
 * 俳句は作者の没後 70 年以上たったもの、名言も著作権の切れた古い言葉だけを入れている。
 * [ja] / [en] は、いまの言語で出す本文（もとが日本語なら英語は訳、もとが英語なら日本語は訳）。
 */
object Quotes {
    data class Quote(val ja: String, val en: String, val by: String, val byEn: String) {
        val text: String get() = if (Lang.en) en else ja
        val author: String get() = if (Lang.en) byEn else by
    }

    /** [epochDay]（日本時間の通し日）から、その日の 1 つを選ぶ。 */
    fun forDay(epochDay: Long): Quote = ALL[Math.floorMod(epochDay, ALL.size.toLong()).toInt()]

    private fun q(ja: String, en: String, by: String, byEn: String) = Quote(ja, en, by, byEn)

    val ALL: List<Quote> = listOf(
        // ------------------------------------------------ 俳句
        q("古池や蛙飛びこむ水の音", "An old pond — a frog jumps in, the sound of water.", "松尾芭蕉", "Matsuo Bashō"),
        q("閑さや岩にしみ入る蝉の声", "How still it is — cicada voices seep into the rocks.", "松尾芭蕉", "Matsuo Bashō"),
        q("夏草や兵どもが夢の跡", "Summer grasses — all that remains of the warriors' dreams.", "松尾芭蕉", "Matsuo Bashō"),
        q("五月雨を集めて早し最上川", "Gathering the early summer rains, how swift the Mogami River.", "松尾芭蕉", "Matsuo Bashō"),
        q("荒海や佐渡によこたふ天河", "A rough sea — across to Sado stretches the Milky Way.", "松尾芭蕉", "Matsuo Bashō"),
        q("旅に病んで夢は枯野をかけ廻る", "Sick on a journey, my dreams wander over withered fields.", "松尾芭蕉", "Matsuo Bashō"),
        q("行く春や鳥啼き魚の目は泪", "Spring is leaving — the birds cry, and the fishes' eyes fill with tears.", "松尾芭蕉", "Matsuo Bashō"),
        q("月日は百代の過客にして、行かふ年も又旅人也", "The days and months are travelers of eternity; the years that come and go are also wayfarers.", "松尾芭蕉", "Matsuo Bashō"),
        q("菜の花や月は東に日は西に", "Rape blossoms — the moon in the east, the sun in the west.", "与謝蕪村", "Yosa Buson"),
        q("春の海終日のたりのたりかな", "The spring sea — all day long, it rises and falls, rises and falls.", "与謝蕪村", "Yosa Buson"),
        q("愁ひつつ岡にのぼれば花いばら", "Climbing the hill in sorrow — wild roses in bloom.", "与謝蕪村", "Yosa Buson"),
        q("月天心貧しき町を通りけり", "The moon at its zenith — I pass through a poor town.", "与謝蕪村", "Yosa Buson"),
        q("方百里雨雲よせぬ牡丹かな", "Not a rain cloud for miles around — a peony in bloom.", "与謝蕪村", "Yosa Buson"),
        q("牡丹散ってうちかさなりぬ二三片", "The peony scatters — two or three petals lie one on another.", "与謝蕪村", "Yosa Buson"),
        q("我と来て遊べや親のない雀", "Come and play with me, little sparrow with no mother.", "小林一茶", "Kobayashi Issa"),
        q("やせ蛙まけるな一茶これにあり", "Skinny frog, don't give up — Issa is here with you.", "小林一茶", "Kobayashi Issa"),
        q("雀の子そこのけそこのけお馬が通る", "Little sparrows, make way, make way — the horse is coming through.", "小林一茶", "Kobayashi Issa"),
        q("露の世は露の世ながらさりながら", "This world of dew is a world of dew — and yet, and yet.", "小林一茶", "Kobayashi Issa"),
        q("名月を取ってくれろと泣く子かな", "A child crying to be given the harvest moon.", "小林一茶", "Kobayashi Issa"),
        q("柿くへば鐘が鳴るなり法隆寺", "I bite a persimmon — the bell of Hōryūji tolls.", "正岡子規", "Masaoka Shiki"),
        q("いくたびも雪の深さを尋ねけり", "Again and again I ask how deep the snow has grown.", "正岡子規", "Masaoka Shiki"),
        q("鶏頭の十四五本もありぬべし", "Cockscombs — there must be fourteen or fifteen of them.", "正岡子規", "Masaoka Shiki"),
        q("分け入つても分け入つても青い山", "Pushing on and on, still the mountains are green.", "種田山頭火", "Taneda Santōka"),
        q("咳をしても一人", "Even when I cough, I am alone.", "尾崎放哉", "Ozaki Hōsai"),
        q("朝顔につるべ取られてもらひ水", "The morning glory has taken my well bucket — I borrow water.", "加賀千代女", "Kaga no Chiyo"),
        q("目には青葉山ほととぎす初鰹", "Green leaves to the eye, a cuckoo in the hills, the first bonito.", "山口素堂", "Yamaguchi Sodō"),
        q("花の雲鐘は上野か浅草か", "A cloud of blossoms — is that bell Ueno or Asakusa?", "松尾芭蕉", "Matsuo Bashō"),
        q("秋深き隣は何をする人ぞ", "Deep autumn — what does my neighbor do, I wonder.", "松尾芭蕉", "Matsuo Bashō"),
        // ------------------------------------------------ ことわざ
        q("石の上にも三年", "Even a stone grows warm if you sit on it for three years.", "ことわざ", "Japanese proverb"),
        q("七転び八起き", "Fall seven times, get up eight.", "ことわざ", "Japanese proverb"),
        q("急がば回れ", "More haste, less speed — take the long way when in a hurry.", "ことわざ", "Japanese proverb"),
        q("継続は力なり", "Continuing is power.", "ことわざ", "Japanese proverb"),
        q("千里の道も一歩から", "A journey of a thousand ri begins with a single step.", "ことわざ", "Japanese proverb"),
        q("塵も積もれば山となる", "Even dust, piled up, becomes a mountain.", "ことわざ", "Japanese proverb"),
        q("果報は寝て待て", "Good luck comes to those who wait.", "ことわざ", "Japanese proverb"),
        q("笑う門には福来る", "Fortune comes to the house that laughs.", "ことわざ", "Japanese proverb"),
        q("雨降って地固まる", "After the rain, the earth hardens.", "ことわざ", "Japanese proverb"),
        q("終わりよければすべてよし", "All's well that ends well.", "ことわざ", "Japanese proverb"),
        q("一期一会", "One time, one meeting — treasure every encounter.", "茶道の言葉", "Tea ceremony saying"),
        q("猿も木から落ちる", "Even monkeys fall from trees.", "ことわざ", "Japanese proverb"),
        q("三人寄れば文殊の知恵", "Three heads together have the wisdom of Manjushri.", "ことわざ", "Japanese proverb"),
        q("好きこそものの上手なれ", "What one likes, one does well.", "ことわざ", "Japanese proverb"),
        q("百聞は一見に如かず", "Seeing once is better than hearing a hundred times.", "ことわざ", "Japanese proverb"),
        q("光陰矢の如し", "Time flies like an arrow.", "ことわざ", "Japanese proverb"),
        q("初心忘るべからず", "Never forget your beginner's mind.", "世阿弥", "Zeami"),
        q("花は桜木、人は武士", "Of flowers, the cherry; of men, the warrior.", "ことわざ", "Japanese proverb"),
        q("負けるが勝ち", "To lose is to win.", "ことわざ", "Japanese proverb"),
        // ------------------------------------------------ 古今の言葉（著作権の切れたもの）
        q("天は人の上に人を造らず、人の下に人を造らず", "Heaven did not create a man above man, nor a man below man.", "福沢諭吉", "Fukuzawa Yukichi"),
        q("少年よ、大志を抱け", "Boys, be ambitious.", "ウィリアム・クラーク", "William S. Clark"),
        q("九十九里を以て百里の半ばとす", "Count ninety-nine of a hundred miles as only the halfway point.", "戦国策", "Zhan Guo Ce"),
        q("学びて思わざれば則ち罔し", "To learn without thinking is useless.", "孔子", "Confucius"),
        q("己の欲せざる所は人に施すこと勿れ", "Do not impose on others what you do not wish for yourself.", "孔子", "Confucius"),
        q("過ちて改めざる、是を過ちと謂う", "Not correcting a mistake — that is the real mistake.", "孔子", "Confucius"),
        q("千里の行も足下より始まる", "A journey of a thousand miles begins beneath one's feet.", "老子", "Laozi"),
        q("上善は水の如し", "The highest good is like water.", "老子", "Laozi"),
        q("彼を知り己を知れば百戦殆うからず", "Know the enemy and know yourself, and you need not fear a hundred battles.", "孫子", "Sun Tzu"),
        q("われ思う、ゆえにわれあり", "I think, therefore I am.", "デカルト", "René Descartes"),
        q("時は金なり", "Time is money.", "ベンジャミン・フランクリン", "Benjamin Franklin"),
        q("天は自ら助くる者を助く", "Heaven helps those who help themselves.", "サミュエル・スマイルズ", "Samuel Smiles"),
        q("今日できることを明日に延ばすな", "Never put off till tomorrow what you can do today.", "ベンジャミン・フランクリン", "Benjamin Franklin"),
        q("早寝早起きは人を健康に、豊かに、賢くする", "Early to bed and early to rise makes a man healthy, wealthy and wise.", "ベンジャミン・フランクリン", "Benjamin Franklin"),
        q("私たちが恐れるべきはただ恐れることそのものだ", "The only thing we have to fear is fear itself.", "F・D・ルーズベルト", "Franklin D. Roosevelt"),
        q("人民の、人民による、人民のための政治", "Government of the people, by the people, for the people.", "エイブラハム・リンカーン", "Abraham Lincoln"),
        q("自分を信じることだ。それが成功の第一の秘訣である", "Self-trust is the first secret of success.", "ラルフ・ワルド・エマソン", "Ralph Waldo Emerson"),
        q("熱意なしに成し遂げられた偉業はない", "Nothing great was ever achieved without enthusiasm.", "ラルフ・ワルド・エマソン", "Ralph Waldo Emerson"),
        q("簡素に、簡素に、簡素に生きよ", "Simplify, simplify, simplify.", "ヘンリー・D・ソロー", "Henry David Thoreau"),
        q("夢に向かって自信を持って進む者は、思わぬ成功に出会う", "If one advances confidently in the direction of his dreams, he will meet with a success unexpected in common hours.", "ヘンリー・D・ソロー", "Henry David Thoreau"),
        q("私たちは、自分が繰り返し行うことの結果である", "We are what we repeatedly do.", "ウィル・デュラント（アリストテレスの要約）", "Will Durant, on Aristotle"),
        q("汝自身を知れ", "Know thyself.", "デルフォイの神託", "Delphic maxim"),
        q("わたしは、わたしが無知であることを知っている", "I know that I know nothing.", "ソクラテス（プラトンによる）", "Socrates, per Plato"),
        q("人生は短く、術は長い", "Life is short, the art is long.", "ヒポクラテス", "Hippocrates"),
        q("障害は道そのものである", "The impediment to action advances action; what stands in the way becomes the way.", "マルクス・アウレリウス", "Marcus Aurelius"),
        q("あなたの人生は、あなたの思考の色に染まる", "The soul becomes dyed with the color of its thoughts.", "マルクス・アウレリウス", "Marcus Aurelius"),
        q("人は、自分が何を持っているかではなく、何を楽しむかで豊かになる", "It is not the man who has too little, but the man who craves more, that is poor.", "セネカ", "Seneca"),
        q("私たちは、実際に苦しむよりも、想像のなかでより多く苦しむ", "We suffer more often in imagination than in reality.", "セネカ", "Seneca"),
        q("今日という日を摘め", "Seize the day.", "ホラティウス", "Horace"),
        q("沈黙は金、雄弁は銀", "Speech is silver, silence is golden.", "トーマス・カーライル", "Thomas Carlyle"),
        q("自分の庭を耕さなければならない", "We must cultivate our garden.", "ヴォルテール", "Voltaire"),
        q("美しいものは、永遠の喜びである", "A thing of beauty is a joy forever.", "ジョン・キーツ", "John Keats"),
        q("冬来たりなば、春遠からじ", "If Winter comes, can Spring be far behind?", "パーシー・ビッシュ・シェリー", "Percy Bysshe Shelley"),
        q("想像力は知識よりも重要だ", "Imagination is more important than knowledge.", "アルベルト・アインシュタイン", "Albert Einstein"),
        q("失敗したのではない。うまくいかない方法を一万通り見つけたのだ", "I have not failed. I've just found 10,000 ways that won't work.", "トーマス・エジソン", "Thomas Edison"),
        q("天才とは 1% のひらめきと 99% の努力である", "Genius is one percent inspiration and ninety-nine percent perspiration.", "トーマス・エジソン", "Thomas Edison"),
        q("私が遠くを見ることができたのは、巨人の肩に乗っていたからだ", "If I have seen further, it is by standing on the shoulders of giants.", "アイザック・ニュートン", "Isaac Newton"),
        q("それでも地球は動く", "And yet it moves.", "ガリレオ・ガリレイ（伝承）", "Galileo (attributed)"),
        q("人事を尽くして天命を待つ", "Do your utmost, then await Heaven's will.", "ことわざ", "Proverb"),
        q("明日は明日の風が吹く", "Tomorrow, tomorrow's wind will blow.", "ことわざ", "Japanese proverb"),
        q("朝の来ない夜はない", "No night is without its morning.", "ことわざ", "Proverb"),
        q("止まない雨はない", "There is no rain that never stops.", "ことわざ", "Proverb"),
        q("年年歳歳花相似たり、歳歳年年人同じからず", "Year after year the flowers look alike; year after year the people are not the same.", "劉希夷", "Liu Xiyi"),
        q("春眠暁を覚えず", "In spring one sleeps, unaware of the dawn.", "孟浩然", "Meng Haoran"),
        q("月々に月見る月は多けれど月見る月はこの月の月", "Many are the months we watch the moon, but this month's moon is the one to watch.", "詠み人知らず", "Anonymous"),
        q("世の中は空しきものと知る時しいよよますます悲しかりけり", "When I learn this world is empty, my sorrow only grows.", "大伴旅人", "Ōtomo no Tabito"),
        q("花の色は移りにけりないたづらに我が身世にふるながめせしまに", "The color of the flowers has faded while I idly gazed upon the long rains.", "小野小町", "Ono no Komachi"),
        q("春はあけぼの", "In spring, the dawn.", "清少納言", "Sei Shōnagon"),
        q("ゆく河の流れは絶えずして、しかも、もとの水にあらず", "The flowing river never stops, and yet the water never stays the same.", "鴨長明", "Kamo no Chōmei"),
        q("祇園精舎の鐘の声、諸行無常の響きあり", "The bells of Gion Shōja ring the impermanence of all things.", "平家物語", "The Tale of the Heike"),
        q("吾輩は猫である。名前はまだ無い", "I am a cat. As yet I have no name.", "夏目漱石", "Natsume Sōseki"),
        q("智に働けば角が立つ。情に棹させば流される", "Work by reason and you grow rigid; pole by feeling and you are swept away.", "夏目漱石", "Natsume Sōseki"),
        q("雨ニモマケズ 風ニモマケズ", "Not losing to the rain, not losing to the wind.", "宮沢賢治", "Miyazawa Kenji"),
    )
}
