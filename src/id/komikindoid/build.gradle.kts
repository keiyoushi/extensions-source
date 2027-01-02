import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KomikIndoID"
    versionCode = 4
    contentWarning = ContentWarning.MIXED
    theme = "komikindo"

    source {
        lang = "id"
        baseUrl = "https://s1.komikindo.ceo"
    }
}
