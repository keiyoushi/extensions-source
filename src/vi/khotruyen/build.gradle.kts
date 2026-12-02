import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KhoTruyen"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        name = "KhoTruyen Manga"
        lang = "vi"
        baseUrl {
            custom("https://khotruyen.site")
        }
    }

    source {
        name = "KhoTruyen Hentai"
        lang = "vi"
        baseUrl {
            custom("https://khotruyen.site")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
