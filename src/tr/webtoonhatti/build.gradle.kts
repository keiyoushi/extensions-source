import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Webtoon Hatti"
    versionCode = 7
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://webtoonhatti.club"
    }
}
