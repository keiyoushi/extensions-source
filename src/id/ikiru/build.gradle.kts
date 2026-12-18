import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ikiru"
    pkgName = "id.mangatale"
    versionCode = 66
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl {
            custom("https://v1.ikiru.wtf")
        }
        versionId = 2
    }
}
