package eu.kanade.tachiyomi.extension.be.anibel

const val PAGE_SIZE = 24

val POPULAR_QUERY = """
query {
  result: getTrends(type: manga, date: month, limit: 200) {
    slug
    title { be }
    poster
  }
}
""".trimIndent()

val LATEST_QUERY = $$"""
query($offset: Int!) {
  result: getUpdatesList(type: MANGA, offset: $offset, limit: $$PAGE_SIZE) {
    totalDocs
    docs {
      slug
      title { be }
      poster
    }
  }
}
""".trimIndent()

val SEARCH_QUERY = $$"""
query($offset: Int!, $filters: MediaFilters) {
  result: getMediaList(mediaType: manga, filters: $filters, offset: $offset, limit: $$PAGE_SIZE) {
    totalDocs
    docs {
      slug
      title { be }
      poster
    }
  }
}
""".trimIndent()

val DETAILS_QUERY = $$"""
query($slug: String!) {
  result: media(slug: $slug, mediaType: manga) {
    slug
    title { be ru en alt }
    description { be }
    poster
    wallpaper
    status
    contentType
    year
    genres
    isBelarusianAuthor
    rating
    ratingStats { total }
    markStats { total }
    translators
    editors
    cleanners
    typpers
    chapters {
      chapter
      endChapter
      title
      released
    }
  }
}
""".trimIndent()

val PAGES_QUERY = $$"""
query($slug: String!, $chapter: Float!) {
  result: chapter(slug: $slug, chapter: $chapter) {
    images { large }
  }
}
""".trimIndent()

val FILTERS_QUERY = """
query {
  result: getFilters(mediaType: manga) {
    genres
    years
    translators
    editors
    cleanners
    typpers
  }
}
""".trimIndent()
