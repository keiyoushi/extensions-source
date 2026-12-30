plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 3

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}
