plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 22

    deeplink {
        path("/..*/..*/..*.html")
    }
}
