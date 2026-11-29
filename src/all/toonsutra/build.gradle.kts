import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonsutra"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

    listOf("en", "hi", "ta", "te", "kn", "ml", "mr", "gu", "bn", "id", "es", "pt").forEach {
        source {
            lang = it
            baseUrl = "https://www.toonsutra.com"
        }
    }

    deeplink {
        host("www.toonsutra.com")
        host("toonsutra.com")
        path("/comic/..*")
        // The site's language codes (Bengali is "be")
        listOf("en", "hi", "ta", "te", "kn", "ml", "mr", "gu", "be", "id").forEach {
            path("/$it/..*/..*")
        }
    }
}

dependencies {
    implementation(project(":lib:i18n"))
}
