import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiZone (Beta)"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://beta.hentaizone.xyz"
    }
}
