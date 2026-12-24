import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ikigai Mangas"
    versionCode = 47
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl {
            custom("https://visualikigai.cmpunjabrashancard.pk")
        }
        versionId = 2
    }

    deeplink {
        path("/series/..*")
    }
}
