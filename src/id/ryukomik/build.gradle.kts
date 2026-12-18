import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ryukomik"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://ryukomik.com"
        lang = "id"
    }

    deeplink {
        path("/komik/.*")
    }
}
