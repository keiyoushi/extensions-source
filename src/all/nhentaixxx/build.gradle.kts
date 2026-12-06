import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NHentai.xxx"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "galleryadults"

    listOf("en", "ja", "zh", "all").forEach { language ->
        source {
            lang = language
            baseUrl = "https://nhentai.xxx"
        }
    }
}
