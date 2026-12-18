import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Banchan Scan"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://banchanscan.fr"
        lang = "fr"
    }

    deeplink {
        path("/webtoon/..*")
    }
}
