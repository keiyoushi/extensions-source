import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dilib"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://dilib.vn")
        }
    }

    deeplink {
        path("/..*.html")
        path("/truyen-tranh/..*.html")
    }
}
