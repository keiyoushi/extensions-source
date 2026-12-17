import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Arabs Hentai"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        name = "هنتاي العرب"
        lang = "ar"
        baseUrl = "https://arabshentai.com"
    }
}
