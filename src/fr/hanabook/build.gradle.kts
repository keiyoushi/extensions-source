import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hana Book"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://www.hana-book.fr"
    }
}
