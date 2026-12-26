import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AcervoEremita"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://acervoeremita.com"
    }

    deeplink {
        path("/work/..*")
    }
}
