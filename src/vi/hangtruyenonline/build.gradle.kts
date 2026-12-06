import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HangTruyenOnline"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl = "https://hangtruyen.online"
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
