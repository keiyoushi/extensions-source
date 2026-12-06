import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toontaku"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://toontaku.com"
        lang = "tr"
    }

    deeplink {
        path("/seri/..*")
    }
}
