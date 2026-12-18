import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Arabs Hentai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        name = "هنتاي العرب"
        lang = "ar"
        baseUrl = "https://arabshentai.com"
    }
}
