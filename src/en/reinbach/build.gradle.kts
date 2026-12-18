import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Reinbach Art"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://reinbachart.com"
    }

    deeplink {
        path("/category/..*")
    }
}
