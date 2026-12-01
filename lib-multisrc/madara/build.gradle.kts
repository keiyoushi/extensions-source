plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 63
    libVersion = "1.6"

    deeplink {
        path("/.*/..*")
    }
}
