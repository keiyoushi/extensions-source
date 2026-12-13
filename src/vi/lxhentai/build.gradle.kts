import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LXManga"
    versionCode = 46
    contentWarning = ContentWarning.NSFW

    source {
        id = 6495630445796108150L
        lang = "vi"
        baseUrl {
            custom("https://lxmanga.top")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
