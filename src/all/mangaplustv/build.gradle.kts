import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MANGA Plus TV (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    // In the site's other languages, most chapters have lost their images
    listOf("en", "ja", "vi", "th", "id").forEach {
        source {
            lang = it
            baseUrl = "https://mangaplus.shueisha.tv"
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
