import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lezhin Comics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "lezhincomics"

    source {
        lang = "en"
        baseUrl = "https://www.lezhinus.com"
    }

    deeplink {
        host("www.lezhinus.com")
        host("lezhinus.com")
        path("/en/comic/..*")
    }
}
