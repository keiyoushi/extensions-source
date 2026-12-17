plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 13

    deeplink {
        path("/seri/..*")
        path("/manga/..*")
    }
}
