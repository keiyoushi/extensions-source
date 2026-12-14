import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Truyen tranh dam my"
    versionCode = 4
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        name = "Truyện tranh đam mỹ"
        lang = "vi"
        baseUrl = "https://truyentranhdammy.site"
    }
}
