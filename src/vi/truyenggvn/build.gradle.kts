import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenGGVN"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyenggvn.com")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
