import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DDToon"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        name = "뚜툰"
        lang = "ko"
        baseUrl {
            mirrors(
                "뚜툰" to "https://ddtoon36.com",
                "별툰" to "https://btoon6.com",
            )
        }
    }

    deeplink {
        path("/mview1.php")
        path("/mview2.php")
    }
}
