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
        lang = "ko"
        baseUrl = "https://www.lezhin.com"
    }

    deeplink {
        host("www.lezhin.com")
        host("lezhin.com")
        host("m.lezhin.com")
        path("/ko/comic/..*")
    }
}
