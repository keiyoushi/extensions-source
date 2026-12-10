import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Danbooru"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://danbooru.donmai.us"
    }

    deeplink {
        path("/pools/..*")
        path("/artists/..*")
        path("/posts/..*")
        path("/posts")
    }
}
