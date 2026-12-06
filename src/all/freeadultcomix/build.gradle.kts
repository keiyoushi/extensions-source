import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Free Adult Comix"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://freeadultcomix.com"
    }

    source {
        lang = "es"
        baseUrl = "https://freeadultcomix.com"
    }

    deeplink {
        path("/..*")
    }
}
