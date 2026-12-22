import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CGBUM"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://cgbum.com"
        lang = "id"
    }

    deeplink {
        path("/komik/..*")
        path("/baca/..*")
    }
}
