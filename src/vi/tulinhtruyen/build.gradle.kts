import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TuLinhTruyen"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl = "https://api.tulinh.workers.dev"
    }

    deeplink {
        path("/manga/..*")
    }
}
