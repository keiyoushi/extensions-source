package eu.kanade.tachiyomi.extension.all.pratilipicomics

import keiyoushi.source.model.SChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PratilipiComicsChapterTest {

    private fun episode(
        id: Long,
        part: Int?,
        title: String = "Episode $part",
        publishedAt: Long? = 1_791_552_694_000L,
        dailyPassLock: Boolean? = false,
        dailyPassAccessible: Boolean? = false,
        gullakCanAccess: Boolean? = null,
        premierCost: Int? = null,
        releaseState: String? = null,
    ) = EpisodeWrapperDto(
        attributes = EpisodeAttributesDto(
            pratilipiId = id,
            title = title,
            displayTitle = title,
            part = part,
            publishedAt = publishedAt,
            dailyPassLock = dailyPassLock,
            dailyPassAccessible = dailyPassAccessible,
            gullak = gullakCanAccess?.let { EpisodeGullakDto(canAccess = it) },
            release = if (premierCost != null || releaseState != null) {
                EpisodeReleaseDto(state = releaseState, premierCost = premierCost)
            } else {
                null
            },
        ),
    )

    private fun buildSeries1800303(): List<EpisodeWrapperDto> = buildList {
        // Parts 1-10: no dailyPassLock, no gullak, no release
        for (part in 1..10) {
            add(episode(id = 6755373559073640L + part, part = part))
        }
        // Part 11: dailyPassLock=true, dailyPassAccessible=true, gullak.canAccess=false
        add(
            episode(
                id = 6755373559154057L,
                part = 11,
                dailyPassLock = true,
                dailyPassAccessible = true,
                gullakCanAccess = false,
            ),
        )
        // Parts 12-59: dailyPassLock=false, gullak.canAccess=false, premierCost=10
        for (part in 12..59) {
            add(
                episode(
                    id = 6755373559454400L + part,
                    part = part,
                    gullakCanAccess = false,
                    premierCost = 10,
                ),
            )
        }
        // Parts 60-63: drafted/pending (publishedAt=null) including duplicate "Episode 61"
        add(episode(id = 6755373560848630L, part = 60, title = "Episode 60", publishedAt = null, releaseState = "PENDING"))
        add(episode(id = 6755373560848636L, part = 61, title = "Episode 61", publishedAt = null, releaseState = "PENDING"))
        add(episode(id = 6755373560848638L, part = 62, title = "Episode 61", publishedAt = null, releaseState = "PENDING"))
        add(episode(id = 6755373560848642L, part = 63, title = "Episode 63", publishedAt = null, releaseState = "PENDING"))
    }

    @Test
    fun `series 1800303 separates all five episode states`() {
        val raw = buildSeries1800303().shuffled()
        val chapters = mapPublishedEpisodesToChapters(raw)

        // 4 drafted/pending episodes skipped -> 59 published chapters in descending order
        assertEquals(59, chapters.size)
        assertEquals(59.0, chapters.first().number!!, 0.0)
        assertEquals(1.0, chapters.last().number!!, 0.0)

        val byPart = chapters.associateBy { it.number!!.toInt() }
        // Parts 1-3: Open
        for (part in 1..3) {
            assertEquals("Part $part should be Open", SChapter.ContentAccess.Open, byPart.getValue(part).contentAccess)
        }
        // Parts 4-59: Locked
        for (part in 4..59) {
            assertEquals("Part $part should be Locked", SChapter.ContentAccess.Locked, byPart.getValue(part).contentAccess)
        }

        // Verify restriction classification stays strictly separated
        val sortedPublished = raw.filter { it.attributes?.publishedAt != null }
            .sortedBy { it.attributes?.part ?: Int.MAX_VALUE }

        // Parts 1-3 (index 0..2): no restriction
        for (idx in 0..2) {
            assertTrue(sortedPublished[idx].attributes!!.restrictionsFor(idx).isEmpty())
        }
        // Parts 4-10 (index 3..9): APP_ONLY only (not DAILY_PASS, not PREMIUM)
        for (idx in 3..9) {
            assertEquals(setOf(EpisodeAccessRestriction.APP_ONLY), sortedPublished[idx].attributes!!.restrictionsFor(idx))
        }
        // Part 11 (index 10): dailyPassAccessible=true -> NOT DAILY_PASS, retains PREMIUM + APP_ONLY
        assertEquals(
            setOf(EpisodeAccessRestriction.PREMIUM, EpisodeAccessRestriction.APP_ONLY),
            sortedPublished[10].attributes!!.restrictionsFor(10),
        )
        // Parts 12-59 (index 11..58): PREMIUM + APP_ONLY (not DAILY_PASS)
        for (idx in 11..58) {
            assertEquals(
                setOf(EpisodeAccessRestriction.PREMIUM, EpisodeAccessRestriction.APP_ONLY),
                sortedPublished[idx].attributes!!.restrictionsFor(idx),
            )
        }
    }

    @Test
    fun `daily pass lock is detected independently even inside first three episodes`() {
        val ep = episode(
            id = 999L,
            part = 2,
            dailyPassLock = true,
            dailyPassAccessible = false,
            gullakCanAccess = null,
        )
        assertEquals(setOf(EpisodeAccessRestriction.DAILY_PASS), ep.attributes!!.restrictionsFor(publishedIndex = 1))
    }

    @Test
    fun `duplicate episode titles preserve unique pratilipiId identifiers`() {
        val raw = listOf(
            episode(id = 6755373560848636L, part = 61, title = "Episode 61"),
            episode(id = 6755373560848638L, part = 62, title = "Episode 61"),
        )
        val chapters = mapPublishedEpisodesToChapters(raw)
        assertEquals(2, chapters.size)
        assertEquals(listOf("6755373560848638", "6755373560848636"), chapters.map { it.url })
        assertEquals(listOf("Episode 61", "Episode 61"), chapters.map { it.name })
    }

    @Test
    fun `kannada 1595766 starting at part 2 opens parts 2 through 4`() {
        val raw = (2..7).map { part -> episode(id = 159576600L + part, part = part) }
        val chapters = mapPublishedEpisodesToChapters(raw).associateBy { it.number!!.toInt() }

        // Index 0, 1, 2 correspond to parts 2, 3, 4 -> all Open
        for (part in 2..4) {
            assertEquals("Part $part should be Open", SChapter.ContentAccess.Open, chapters.getValue(part).contentAccess)
        }
        // Index 3, 4, 5 correspond to parts 5, 6, 7 -> all Locked
        for (part in 5..7) {
            assertEquals("Part $part should be Locked", SChapter.ContentAccess.Locked, chapters.getValue(part).contentAccess)
        }
    }

    @Test
    fun `marathi 703927 single episode series stays open`() {
        val chapters = mapPublishedEpisodesToChapters(listOf(episode(id = 70392701L, part = 1)))
        assertEquals(1, chapters.size)
        assertEquals(SChapter.ContentAccess.Open, chapters.single().contentAccess)
    }

    @Test
    fun `unpublished episode before published episodes does not shift index`() {
        val raw = listOf(
            episode(id = 1L, part = 1, publishedAt = null),
            episode(id = 2L, part = 2),
            episode(id = 3L, part = 3),
            episode(id = 4L, part = 4),
            episode(id = 5L, part = 5),
        )
        val chapters = mapPublishedEpisodesToChapters(raw).associateBy { it.number!!.toInt() }
        assertEquals(4, chapters.size)
        assertEquals(SChapter.ContentAccess.Open, chapters.getValue(2).contentAccess)
        assertEquals(SChapter.ContentAccess.Open, chapters.getValue(3).contentAccess)
        assertEquals(SChapter.ContentAccess.Open, chapters.getValue(4).contentAccess)
        assertEquals(SChapter.ContentAccess.Locked, chapters.getValue(5).contentAccess)
    }

    @Test
    fun `repeated parsing across multiple series does not leak index state`() {
        val s1First = mapPublishedEpisodesToChapters(buildSeries1800303())
        val kannada = mapPublishedEpisodesToChapters((2..7).map { episode(id = 159576600L + it, part = it) })
        val marathi = mapPublishedEpisodesToChapters(listOf(episode(id = 70392701L, part = 1)))
        val s1Second = mapPublishedEpisodesToChapters(buildSeries1800303())

        assertEquals(SChapter.ContentAccess.Open, marathi.single().contentAccess)
        assertEquals(SChapter.ContentAccess.Open, kannada.first { it.number == 4.0 }.contentAccess)
        assertEquals(s1First.map { Triple(it.url, it.number, it.contentAccess) }, s1Second.map { Triple(it.url, it.number, it.contentAccess) })
    }

    @Test
    fun `user session lifts web app-only cutoff while preserving premium and daily pass locks`() {
        val raw = buildSeries1800303()
        val chapters = mapPublishedEpisodesToChapters(raw, hasUserSession = true)
        assertEquals(59, chapters.size)

        val byPart = chapters.associateBy { it.number!!.toInt() }
        // Parts 1-10: no dailyPassLock, no gullak, no premierCost -> Open in Android reader mode
        for (part in 1..10) {
            assertEquals("Part $part should be Open with user session", SChapter.ContentAccess.Open, byPart.getValue(part).contentAccess)
        }
        // Part 11 (gullak.canAccess=false) & Parts 12-59 (premierCost=10, gullak.canAccess=false) -> Locked
        for (part in 11..59) {
            assertEquals("Part $part should remain Locked with user session", SChapter.ContentAccess.Locked, byPart.getValue(part).contentAccess)
        }

        // Verify exact restriction sets omit APP_ONLY when hasUserSession=true
        val sortedPublished = raw.filter { it.attributes?.publishedAt != null }
            .sortedBy { it.attributes?.part ?: Int.MAX_VALUE }
        assertTrue(sortedPublished[3].attributes!!.restrictionsFor(publishedIndex = 3, hasUserSession = true).isEmpty())
        assertEquals(
            setOf(EpisodeAccessRestriction.PREMIUM),
            sortedPublished[10].attributes!!.restrictionsFor(publishedIndex = 10, hasUserSession = true),
        )
        assertEquals(
            setOf(EpisodeAccessRestriction.PREMIUM),
            sortedPublished[11].attributes!!.restrictionsFor(publishedIndex = 11, hasUserSession = true),
        )
    }

    @Test
    fun `extractImageUrls preserves multi-chapter page order and apk url format`() {
        val data = EpisodeWebDataDto(
            pratilipiId = 6755373559073658L,
            content = EpisodeContentWrapperDto(
                imageBaseUrl = "https://cdn.example.com/pratilipi/content/image",
                content = EpisodeContentBodyDto(
                    chapters = listOf(
                        EpisodeChapterDto(
                            pages = listOf(
                                EpisodePageDto(
                                    pagelets = listOf(
                                        EpisodePageletDto("IMAGE", EpisodePageletDataDto("p1.webp", 1080, 1920, 1)),
                                        EpisodePageletDto("TEXT", EpisodePageletDataDto("ignored.txt", null, null, null)),
                                        EpisodePageletDto("IMAGE", EpisodePageletDataDto("   ", 1080, 1920, 1)),
                                    ),
                                ),
                            ),
                        ),
                        EpisodeChapterDto(
                            pages = listOf(
                                EpisodePageDto(
                                    pagelets = listOf(
                                        EpisodePageletDto("IMAGE", EpisodePageletDataDto("p2.webp", 1080, 2400, 1)),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(
                "https://cdn.example.com/pratilipi/content/image?pratilipiId=6755373559073658&name=p1.webp",
                "https://cdn.example.com/pratilipi/content/image?pratilipiId=6755373559073658&name=p2.webp",
            ),
            extractImageUrls(data),
        )
    }

    @Test
    fun `extractImageUrls handles missing base url and null content safely`() {
        val empty = EpisodeWebDataDto(pratilipiId = 1L, content = null)
        assertTrue(extractImageUrls(empty).isEmpty())

        val fallback = EpisodeWebDataDto(
            pratilipiId = 42L,
            content = EpisodeContentWrapperDto(
                imageBaseUrl = null,
                content = EpisodeContentBodyDto(
                    chapters = listOf(
                        EpisodeChapterDto(
                            pages = listOf(
                                EpisodePageDto(
                                    pagelets = listOf(
                                        EpisodePageletDto("IMAGE", EpisodePageletDataDto("a.jpg", 800, 1200, 1)),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(
            listOf("$DEFAULT_IMAGE_BASE_URL?pratilipiId=42&name=a.jpg"),
            extractImageUrls(fallback),
        )
    }

    @Test
    fun `login error extraction prioritizes field errors then message then http fallback`() {
        assertEquals(
            "Invalid email.",
            extractLoginErrorMessage(LoginResponseDto(null, "Server msg", "Invalid email.", null), 400),
        )
        assertEquals(
            "Enter password.",
            extractLoginErrorMessage(LoginResponseDto(null, "Server msg", null, "Enter password."), 400),
        )
        assertEquals(
            "Access Token is invalid",
            extractLoginErrorMessage(LoginResponseDto(null, "Access Token is invalid", null, null), 401),
        )
        assertEquals(
            "Pratilipi login failed (HTTP 500).",
            extractLoginErrorMessage(null, 500),
        )
    }

    @Test
    fun `resolveAuthenticatedToken prefers body then header then bound guest token`() {
        assertEquals(
            "body-tok",
            resolveAuthenticatedToken(LoginResponseDto("body-tok", null, null, null), "hdr-tok", "guest-tok"),
        )
        assertEquals(
            "hdr-tok",
            resolveAuthenticatedToken(LoginResponseDto(null, null, null, null), "hdr-tok", "guest-tok"),
        )
        assertEquals(
            "guest-tok",
            resolveAuthenticatedToken(null, null, "guest-tok"),
        )
    }
}
