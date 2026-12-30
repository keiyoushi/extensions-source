import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaToon (Limited)"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    listOf("zh", "en", "id", "vi", "es", "th", "fr", "pt-BR", "de", "it", "ar").forEach {
        source {
            lang = it
            baseUrl = when (it) {
                "fr", "de", "it", "ar" -> "https://$it.mangatoon.mobi"
                else -> "https://mangatoon.mobi"
            }
            if (it == "pt-BR") id = 2064722193112934135
        }
    }

    deeplink {
        host("mangatoon.mobi")
        host("fr.mangatoon.mobi")
        host("de.mangatoon.mobi")
        host("it.mangatoon.mobi")
        host("ar.mangatoon.mobi")
        host("h5.mangatoon.mobi")
        host("mangatooncom.vn")
        path("/..*")
    }
}
