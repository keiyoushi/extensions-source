import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CBHentai"
    versionCode = 42
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "vi"
        baseUrl {
            custom("https://2tencb.pro")
        }
        id = 823638192569572166L
    }

    deeplink {
        path("/read/..*")
    }
}
