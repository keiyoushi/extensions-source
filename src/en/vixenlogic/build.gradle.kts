import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vixen Logic"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://www.vixenlogic.com"
        lang = "en"
    }

    deeplink {
        path("/..*")
    }
}
