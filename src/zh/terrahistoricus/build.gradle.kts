import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Terra Historicus"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        name = "泰拉记事社"
        lang = "zh"
        baseUrl = "https://comic.hypergryph.com"
    }
}
