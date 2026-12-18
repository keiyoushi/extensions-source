import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiBox"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl = "https://hentaibox.top"
    }

    deeplink {
        path("/truyen/..*")
        path("/the-loai/..*")
        path("/danh-sach")
        path("/tim-kiem")
    }
}
