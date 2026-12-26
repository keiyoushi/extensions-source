package eu.kanade.tachiyomi.extension.zh.laimanhua

val CATEGORIES = listOf(
    "少年热血" to "rexue",
    "武侠格斗" to "gedou",
    "科幻魔幻" to "kehuan",
    "竞技体育" to "jingji",
    "爆笑喜剧" to "gaoxiao",
    "侦探推理" to "tuili",
    "恐怖灵异" to "kongbu",
    "耽美人生" to "danmei",
    "少女爱情" to "shaonv",
    "恋爱生活" to "lianai",
) + ('A'..'Z').map { "$it" to "letter${it.lowercase()}" }
