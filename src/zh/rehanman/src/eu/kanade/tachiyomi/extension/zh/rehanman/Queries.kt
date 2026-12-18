package eu.kanade.tachiyomi.extension.zh.rehanman

const val ENTRIES_QUERY: String = $$"""
    query ($inputs: InputEntries) {
        entries(inputs: $inputs) {
            docs {
                title
                title_normalized
                thumbnail
            }
            totalPages
        }
    }
"""

const val ENTRY_QUERY: String = $$"""
    query ($inputs: InputEntries) {
        entry(inputs: $inputs) {
            title
            title_normalized
            thumbnail
            description
            status
            modified_date
            authors { name }
            genres { name }
            entries_setting { premium }
            entries_data {
                volume_name
                chapters {
                    name
                    index
                }
            }
        }
    }
"""

const val PAGES_QUERY: String = $$"""
    query ($inputs: InputEntries) {
        entry(inputs: $inputs) {
            title
            title_normalized
            entries_data {
                volume_name
                chapters {
                    name
                    index
                    images
                }
            }
        }
    }
"""

const val GENRES_QUERY: String = $$"""
    query ($limit: Int) {
        genres(limit: $limit) {
            name
            uid
        }
    }
"""
