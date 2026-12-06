import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CuuTruyen (unoriginal)"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl = "https://cuutruyen.moe"
    }

    deeplink {
        path("/truyen/..*")
    }
}
