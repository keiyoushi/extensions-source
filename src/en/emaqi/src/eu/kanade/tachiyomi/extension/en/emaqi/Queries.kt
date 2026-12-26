package eu.kanade.tachiyomi.extension.en.emaqi

val SERIES_QUERY = $$"""
    query FetchHomeSection($slug: String!, $mangaAfter: String) {
      homeSection(slug: $slug) {
        mangaConn(first: 40, after: $mangaAfter) {
          edges {
            node {
              comic {
                comicId
                slug
                title
                cover {
                  url
                }
              }
            }
          }
          pageInfo {
            hasNextPage
            endCursor
          }
        }
      }
    }
""".trimIndent()

val SEARCH_QUERY = $$"""
    query SearchResultComics($input: SearchInput!) {
      searchComics(input: $input) {
        comics {
          comicId
          slug
          title
          cover {
            url
          }
        }
        hasNextPage
      }
    }
""".trimIndent()

private val COMIC_DETAILS_FRAGMENT = """
    fragment ComicDetails on Comic {
      comicId
      slug
      title
      titleJa
      titleSearchLatin
      synopsis
      rating
      creators
      publisher
      completed
      totalLikes
      cover {
        url
      }
      genres {
        ... on Tag {
          name
        }
      }
    }
""".trimIndent()

val COMIC_BY_SLUG_QUERY = $$"""
    query FetchComicBySlug($slug: String!) {
      comic(slug: $slug) {
        ...ComicDetails
      }
    }
""".trimIndent() + "\n" + COMIC_DETAILS_FRAGMENT

val COMIC_QUERY = $$"""
    query FetchComicData($comicId: String!) {
      comicVolumes(comicId: $comicId) {
        comic {
          ...ComicDetails
        }
        volumes {
          comicId
          volumeNumber
          eisbn
          slug
          name
          cover {
            url
          }
          trialPage
          purchased
          free
          releasesAt
        }
      }

      chapters(comicId: $comicId) {
        comicId
        chapterNumber
        linkVolumeNumber
        name
        cover {
          url
        }
        purchased
        free
        releasesAt
      }
    }
""".trimIndent() + "\n" + COMIC_DETAILS_FRAGMENT

val RELATED_QUERY = $$"""
    query FetchReaderEndSections($comicId: String!) {
      readerEndSections(comicId: $comicId) {
        items {
          manga {
            comic {
              comicId
              slug
              title
              cover {
                url
              }
            }
          }
        }
      }
    }
""".trimIndent()

val CHAPTER_QUERY = $$"""
    query FetchChapterContents($comicId: String!, $chapterNumber: Int!) {
      chapter(comicId: $comicId, chapterNumber: $chapterNumber) {
        contents {
          pages {
            url
          }
          hash
        }
      }
    }
""".trimIndent()

val VOLUME_QUERY = $$"""
    query FetchMangaContents($comicId: String!, $volumeNumber: Int!) {
      manga(comicId: $comicId, volumeNumber: $volumeNumber) {
        contents {
          pages {
            url
          }
          hash
        }
      }
    }
""".trimIndent()
