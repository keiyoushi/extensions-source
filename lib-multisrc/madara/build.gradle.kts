plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
    api(project(":lib:webshield"))
}

keiyoushi {
    baseVersionCode = 69

    deeplink {
        path("/.*/..*")
    }
}
