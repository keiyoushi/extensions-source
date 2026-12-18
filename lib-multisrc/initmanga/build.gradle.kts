plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 12

    deeplink {
        path("/seri/..*")
        path("/manga/..*")
    }
}
