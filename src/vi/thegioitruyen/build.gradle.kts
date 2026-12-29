import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TheGioiTruyen"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl = "https://thegioitruyen.vn"
    }

    deeplink {
        path("/truyen/..*")
    }
}
