import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CapibaraTraductor"
    versionCode = 6
    contentWarning = ContentWarning.MIXED
    pkgName = "es.capibaratraductor"

    source {
        lang = "es"
        baseUrl = "https://capibaratraductor.com"
    }

    source {
        name = "CapybaraTranslator"
        lang = "en"
        baseUrl = "https://capybaratranslator.com"
    }

    source {
        name = "CapivaraTradutor"
        lang = "pt-BR"
        baseUrl = "https://capivaratradutor.com"
    }

    deeplink {
        path("/.*/manga/..*")
        path("/red/.*/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:i18n"))
}
