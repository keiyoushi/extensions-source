package eu.kanade.tachiyomi.extension.pt.traducoesdolipe

import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import org.jsoup.nodes.Document

@Source
abstract class TraducoesDoLipe : ZeistManga() {
    override val supportsLatest = false

    override val includedCategories = listOf("Projeto")
    override val chapterCategory = "Capítulo"

    override val hasFilters = true
    override val hasStatusFilter = false
    override val hasTypeFilter = false
    override val hasLanguageFilter = false
    override val hasGenreFilter = true

    override val mangaDetailsSelector = ".main-content"
    override val mangaDetailsSelectorAuthor = "li:contains(Autor) > span"
    override val mangaDetailsSelectorArtist = "li:contains(Ilustração) > span"
    override val mangaDetailsSelectorDescription = ".synopsis"
    override val mangaDetailsSelectorGenres = ".genres a"
    override val mangaDetailsSelectorStatus = ".status"

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        originalLanguage = comicTypeLanguage(document.selectFirst(".type")?.text())
        extraInfo = listOf("Ano", "Parceria").map { label ->
            val value = document.selectFirst("li:matchesOwn(^$label$) > span")?.text()
            SManga.ExtraInfo(label, value?.takeUnless { it == "?" || it == "Nenhuma" })
        }
    }

    override fun getChapterFeedUrl(doc: Document, mangaTitle: String): String {
        val label = PROJECT_NAME_REGEX.find(
            doc.selectFirst("script:containsData(catNameProject)")!!.html(),
        )!!.groupValues[1]
        return super.getChapterFeedUrl(doc, label)
    }

    override fun pageListParse(document: Document): List<Page> {
        val pages = document.selectFirst(".chapter script")!!.html().let {
            PAGES_REGEX.find(it)!!.groups[1]!!.value.parseAs<List<String>>()
        }
        return pages.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl.toOriginalSize())
        }
    }

    companion object {
        private val PROJECT_NAME_REGEX = """=\s+?\('([^']+)""".toRegex()
        private val PAGES_REGEX = """=(\[[^]]+])""".toRegex()
    }
}
