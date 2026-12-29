import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lezhin"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "balcony"

    source {
        lang = "es"
        baseUrl = "https://www.lezhin.es"
    }

    source {
        lang = "fr"
        baseUrl = "https://www.lezhinfr.com"
    }

    source {
        lang = "de"
        baseUrl = "https://www.lezhinde.com"
    }

    source {
        lang = "th"
        baseUrl = "https://www.lezhinth.com"
    }
}
