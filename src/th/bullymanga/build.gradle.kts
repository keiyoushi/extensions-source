import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bully Manga"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://bully-manga.com"
        lang = "th"
    }

    deeplink {
        path("/..*")
    }
}
