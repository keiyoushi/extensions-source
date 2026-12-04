plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 62
    libVersion = "1.6"

    deeplink {
        path("/.*/..*")
    }
}
