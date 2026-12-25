plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/detail/..*")
        path("/viewer/..*")
    }
}
