import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toomics"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    // Ids from when the sources were named "Toomics (Only free chapters)"
    mapOf(
        "en" to 7004582542854505662L,
        "zh-Hans" to 2191753978421234924L,
        "zh-Hant" to 371640888113435809L,
        "es-419" to 7362369816539610504L,
        "es" to 4863693274136077953L,
        "it" to 7652402685655897221L,
        "de" to 4230797637510582729L,
        "fr" to 2289891939341407590L,
        "pt-BR" to 4488498756724948818L,
    ).forEach { (langCode, sourceId) ->
        source {
            lang = langCode
            baseUrl = "https://global.toomics.com"
            id = sourceId
        }
    }

    listOf("ja", "ko", "th").forEach { langCode ->
        source {
            lang = langCode
            baseUrl = "https://global.toomics.com"
        }
    }

    deeplink {
        path("/.*/webtoon/episode/toon/..*")
        path("/.*/webtoon/detail/code/..*")
    }
}

dependencies {
    implementation(project(":lib:i18n"))
}
