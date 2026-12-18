import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "The Interpretation of Shadows"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://tioscomic.com"
    }

    deeplink {
        path("/archives/comic/..*")
    }
}
