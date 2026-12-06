import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ClanManhwa"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zinmangaart"

    source {
        baseUrl = "https://www.clanmanhwa.com"
        lang = "en"
    }
}
