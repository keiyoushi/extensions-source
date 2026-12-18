import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AeroToon"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://aerotoon.vercel.app"
    }

    deeplink {
        path("/seri/..*")
        path("/series/..*")
        path("/tur/..*")
    }
}
