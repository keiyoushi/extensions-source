import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Futapo"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://futapo.com"
        lang = "en"
    }

    deeplink {
        path("/..*")
    }
}
