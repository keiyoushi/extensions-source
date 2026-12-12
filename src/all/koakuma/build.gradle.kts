import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Koakuma"
    versionCode = 6
    contentWarning = ContentWarning.NSFW
    pkgName = "all.koharu"

    source {
        lang = "all"
        baseUrl {
            mirrors("https://koakuma.moe", "https://koakuma.si")
        }
    }

    deeplink {
        path("/g/..*")
    }

    deeplink {
        host("niyaniya.moe")
        path("/g/..*/..*")
    }
}
