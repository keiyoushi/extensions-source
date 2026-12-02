import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Softkomik"
    versionCode = 7
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

    source {
        lang = "id"
        baseUrl {
            mirrors(
                "https://softkomik.app",
                "https://v2.softkomik.online",
            )
        }
    }

    deeplink {
        host("softkomik.app")
        host("v2.softkomik.online")
        host("www.softkomik.app")
        host("softkomik.online")
        path("/..*")
    }
}
