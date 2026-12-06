package eu.kanade.tachiyomi.extension.ja.comicdays

import eu.kanade.tachiyomi.multisrc.gigaviewer.PurchaseInfo
import eu.kanade.tachiyomi.multisrc.gigaviewer.ReadableProduct
import eu.kanade.tachiyomi.source.model.SChapter
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

class ReadableProductTest {

    @Test
    fun publisherPreservesDownloadIdentity() {
        val chapter = liveProduct.toSChapter(
            isUnavailable = false,
            publisher = "講談社",
            chapterFactory = ::TestSChapter,
        )

        assertEquals("講談社", chapter.scanlator)
        assertEquals("講談社_💴 最終話　カノジョも彼女", "${chapter.scanlator}_${chapter.name}")
        assertEquals("14079602755480402924", chapter.url)
    }

    @Test
    fun blankPublisherPreservesUnprefixedDownloadIdentity() {
        val chapter = liveProduct.toSChapter(
            isUnavailable = false,
            chapterFactory = ::TestSChapter,
        )

        assertEquals("", chapter.scanlator)
        assertEquals("💴 最終話　カノジョも彼女", chapter.name)
    }

    @Test
    fun volumeAndPaidPrefixDoNotChangePublisherIdentity() {
        val product = ReadableProduct(
            readableProductId = "9253191257982514341",
            title = "144話",
            displayOpenAt = "2026-12-01T00:00:00Z",
            viewerUri = "https://shonenjumpplus.com/volume/9253191257982514341/",
            purchaseInfo = PurchaseInfo(canRead = false, unavailable = false),
            status = null,
        )

        val chapter = product.toSChapter(
            isUnavailable = false,
            publisher = "集英社",
            chapterFactory = ::TestSChapter,
        )

        assertEquals("集英社", chapter.scanlator)
        assertEquals("集英社_💴 (Volume) 144話", "${chapter.scanlator}_${chapter.name}")
        assertEquals("volume", chapter.memo["type"]!!.string)
    }

    private companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() {
            Injekt.addSingleton(Json { ignoreUnknownKeys = true })
        }

        val liveProduct by lazy {
            """
                {
                  "readable_product_id": "14079602755480402924",
                  "title": "最終話　カノジョも彼女",
                  "display_open_at": null,
                  "viewer_uri": "https://comic-days.com/episode/14079602755480402924",
                  "purchase_info": {
                    "can_read": false,
                    "unavailable": false
                  },
                  "status": null
                }
            """.trimIndent().parseAs<ReadableProduct>()
        }
    }
}

private class TestSChapter : SChapter {
    override var url = ""
    override var name = ""
    override var chapter_number = 0f
    override var scanlator: String? = null
    override var date_upload = 0L
    override var memo = JsonObject(emptyMap())
}
