import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kiryuu"
    versionCode = 53
    contentWarning = ContentWarning.MIXED
    theme = "natsuid"

    source {
        lang = "id"
        baseUrl {
            custom("https://v8.kiryuu.to")
        }
        // Formerly "Kiryuu (WP Manga Stream)"
        id = 3639673976007021338L
    }
}
