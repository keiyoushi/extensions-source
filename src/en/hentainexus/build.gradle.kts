import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiNexus"
    versionCode = 22
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://hentainexus.com"
    }

    deeplink {
        host("hentainexus.com")
        path("/view/..*")
    }
}
