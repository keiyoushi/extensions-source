import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Merlin Shoujo"
    versionCode = 31
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://merlinshoujo.com"
    }

    deeplink {
        path("/..*")
    }
}
