import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Newtoki (SBXH)"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl {
            custom("https://sbxh9.com")
        }
    }

    deeplink {
        path("/webtoon/..*")
        path("/manhwa/..*")
    }
}
