package eu.kanade.tachiyomi.extension.ru.allhentai

import eu.kanade.tachiyomi.multisrc.grouple.GroupLe
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import org.jsoup.nodes.Document

@Source
abstract class AllHentai : GroupLe() {

    override val siteId: Int get() = if (baseUrl == "https://x.ahen.me") {
        11
    } else {
        1
    }
    override val authApiUrl: String get() = "https://z.qawa.org"

    override fun authGuard(document: Document) {
        document.select("script:containsData(UI.ViewContext)").joinToString().let {
            if (it.contains("useContext('blockedForAnonymous") && document.selectFirst(".user-avatar") == null) {
                throw Exception("Для просмотра контента необходима авторизация через WebView\uD83C\uDF0E")
            }
        }
    }

    // =========================== Manga ============================
    override val tagsSelector: String = ".cr-tags .cr-tags__item:not(.cr-tags__item--misc) span:not(.text-secondary)"
    override val descriptionSelector: String = ".cr-description__content"
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // ahen.me sometimes sets url as id, for manga with paid chapters, while allhen.online can have only 'slug' in url.
        // If baseUrl are not ahen.me and url are only numbers -> it's an old entry from ahen.me opened with new base url
        // Throw message to migrate
        if (baseUrl == "https://20.allhen.online" && manga.url.matches(checkManga)) {
            throw Exception("URL серии изменился. Перенесите/мигрируйте с $name на $name, чтобы обновить информацию")
        }
        return super.getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
    }

    companion object {
        private val checkManga = """^/\d+$""".toRegex()
    }
}
