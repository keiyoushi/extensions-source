package eu.kanade.tachiyomi.extension.en.allanime

const val POPULAR_QUERY: String = $$"""
    query (
        $type: VaildPopularTypeEnumType!
        $size: Int!
        $page: Int
        $dateRange: Int
        $allowAdult: Boolean
        $allowUnknown: Boolean
    ) {
        queryPopular(
            type: $type
            size: $size
            dateRange: $dateRange
            page: $page
            allowAdult: $allowAdult
            allowUnknown: $allowUnknown
        ) {
            recommendations {
                anyCard {
                    _id
                    name
                    thumbnail
                    englishName
                }
            }
        }
    }
"""

const val SEARCH_QUERY: String = $$"""
    query (
        $search: SearchInput
        $size: Int
        $page: Int
        $translationType: VaildTranslationTypeMangaEnumType
        $countryOrigin: VaildCountryOriginEnumType
    ) {
        mangas(
            search: $search
            limit: $size
            page: $page
            translationType: $translationType
            countryOrigin: $countryOrigin
        ) {
            edges {
                _id
                name
                thumbnail
                englishName
            }
        }
    }
"""

const val UPDATE_QUERY: String = $$"""
    query ($id: String!, $showId: String!, $search: SearchInput) {
        manga(_id: $id, search: $search) {
            _id
            name
            englishName
            nativeName
            altNames
            thumbnail
            banner
            description
            authors
            genres
            tags
            status
            countryOfOrigin
            airedStart
            magazine
            isAdult
            malId
            aniListId
            relatedMangas
            pageStatus {
                views
                userScoreCount
                userScoreAverValue
            }
            availableChaptersDetail
        }
        episodeInfos(
            showId: $showId
            episodeNumStart: 0
            episodeNumEnd: 9999
        ) {
            episodeIdNum
            notes
            uploadDates
            thumbnails
        }
    }
"""

const val RELATED_QUERY: String = $$"""
    query (
        $ids: [String!]!
        $search: SearchInput
        $fewerGenresSearch: SearchInput
        $size: Int
        $translationType: VaildTranslationTypeMangaEnumType
    ) {
      mangas(
          search: $search
          limit: $size
          translationType: $translationType
      ) {
        edges {
          _id
          name
          thumbnail
          englishName
        }
      }
      fewerGenresSearch: mangas(
          search: $fewerGenresSearch
          limit: $size
          translationType: $translationType
      ) {
        edges {
          _id
          name
          thumbnail
          englishName
        }
      }
      mangasWithIds(ids: $ids) {
        _id
        name
        thumbnail
        englishName
      }
    }
"""

const val PAGES_QUERY: String = $$"""
    query (
        $mangaId: String!
        $translationType: VaildTranslationTypeMangaEnumType!
        $chapterString: String!
        $limit: Int!
        $offset: Int
    ) {
        chapterPages(
            mangaId: $mangaId
            translationType: $translationType
            chapterString: $chapterString
            limit: $limit
            offset: $offset
        ) {
            edges {
                pictureUrls
                pictureUrlHead
            }
            manga {
                _id
                countryOfOrigin
            }
        }
    }
"""
