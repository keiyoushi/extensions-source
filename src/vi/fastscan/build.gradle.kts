import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FastScan"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://fastscan.org")
        }
    }

    deeplink {
        path("/..*")
    }
}
