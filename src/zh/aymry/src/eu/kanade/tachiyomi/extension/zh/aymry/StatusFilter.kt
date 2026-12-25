package eu.kanade.tachiyomi.extension.zh.aymry

import eu.kanade.tachiyomi.source.model.Filter

class StatusFilter : Filter.Select<String>("进度", arrayOf("全部", "连载中", "已完结")) {
    val selected get() = arrayOf("3", "4", "1")[state]
}
