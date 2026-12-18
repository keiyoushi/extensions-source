import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Taiyō"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://taiyo.moe"
    }

    deeplink {
        host("taiyo.moe")
        path("/media/..*")
    }
}
