plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 11

    deeplink {
        path("/seri/..*")
        path("/manga/..*")
    }
}
