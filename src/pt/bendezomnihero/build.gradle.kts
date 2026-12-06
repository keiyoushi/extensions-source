import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BenDezOmniHero"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt"
        baseUrl = "https://bendezomnihero.blogspot.com"
    }
}
