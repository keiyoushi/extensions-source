import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toptoon"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://toptoon.com"
    }

    deeplink {
        path("/comic/ep_list/..*")
        path("/comic/ep_view/..*")
    }
}
