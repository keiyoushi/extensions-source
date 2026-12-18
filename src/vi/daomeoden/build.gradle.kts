import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DaoMeoDen"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://daomeoden.net")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
        path("/doc-truyen-tranh/..*")
    }
}
