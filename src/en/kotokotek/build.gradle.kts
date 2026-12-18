import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kotokotek"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://kotokotek.wixsite.com"
    }

    deeplink {
        path("/kotokot-webcomics/..*")
    }
}
