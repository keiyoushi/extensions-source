import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DxD Fansub"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "golgebahcesi"

    source {
        lang = "tr"
        baseUrl = "https://dxdfansub.com"
    }
}
