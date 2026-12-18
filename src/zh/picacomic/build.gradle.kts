import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Picacomic"
    versionCode = 15
    contentWarning = ContentWarning.NSFW

    source {
        name = "哔咔漫画"
        lang = "zh"
        baseUrl = "https://manhuabika.com"
    }

    deeplink {
        path("/comic/..*")
    }
}
