import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Truyen tranh dam my"
    versionCode = 3
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        name = "Truyện tranh đam mỹ"
        lang = "vi"
        baseUrl = "https://truyentranhdammyy.site"
    }
}
