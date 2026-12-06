plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 2

    deeplink {
        path("/.*/..*")
        path("/..*")
    }
}
