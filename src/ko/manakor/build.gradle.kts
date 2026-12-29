import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manakor"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "마나코"
        lang = "ko"
        baseUrl {
            custom("https://012.manakor.com")
        }
    }

    deeplink {
        host("*.manakor.com")
        path("/..*")
    }
}
