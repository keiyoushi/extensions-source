import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Doro Toons"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://dorotoons.com"
    }

    deeplink {
        path("/series/..*")
    }
}
