import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMori"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://mangamori.dev")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
