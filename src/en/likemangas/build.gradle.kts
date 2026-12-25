import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LikeMangas (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "hentaireadio"

    source {
        lang = "en"
        baseUrl = "https://likemangas.org"
    }

    deeplink {
        path("/comic/..*")
    }
}
