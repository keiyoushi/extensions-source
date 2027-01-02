import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DU Assam Archive"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "as"
        baseUrl = "https://duasmdig.assamarchive.org/DU_ARCHIVE"
    }

    deeplink {
        path("/DU_ARCHIVE/user/book/reader")
        path("/DU_ARCHIVE/user/manuscript/reader")
    }
}
