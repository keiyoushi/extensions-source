import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Colorized Mangas"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://colorizedmangas.com"
        lang = "en"
    }

    deeplink {
        path("/..*")
    }
}
