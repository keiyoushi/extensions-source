package eu.kanade.tachiyomi.extension.zh.bilimanga

private const val FIXED_PAGES = 5

fun <T> List<T>.toReaderOrder(chapterId: Long): List<T> {
    val count = size - FIXED_PAGES
    if (count <= 1) return this

    val order = IntArray(count) { it }
    var state = chapterId * 533 + 373
    for (i in count - 1 downTo 1) {
        state = (state * 9302 + 49397) % 233280
        val j = (state / 233280.0 * (i + 1)).toInt()
        order[i] = order[j].also { order[j] = order[i] }
    }

    val result = toMutableList()
    order.forEachIndexed { domIndex, readerIndex -> result[FIXED_PAGES + readerIndex] = this[FIXED_PAGES + domIndex] }
    return result
}
