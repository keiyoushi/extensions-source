import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ikmmh"
    versionCode = 5
    contentWarning = ContentWarning.NSFW

    source {
        name = "爱看漫"
        lang = "zh"
        baseUrl = "https://ymcdnyfqdapp.ikmmh.com"
    }

    deeplink {
        path("/book/..*")
    }
}
