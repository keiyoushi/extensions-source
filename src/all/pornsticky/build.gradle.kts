import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "PornSticky"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://pornsticky.com"
    }

    deeplink {
        host("pornsticky.com")
        host("www.pornsticky.com")
        path("/..*")
    }
}
