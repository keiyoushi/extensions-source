import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Solo Leveling Manga Manhwa Online"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mangacatalog"

    source {
        lang = "en"
        baseUrl = "https://ww5.readsololeveling.org"
    }
}
