import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiVNReal"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://hentaivnreal.com")
        }
    }

    deeplink {
        path("/truyen/.*")
    }
}
