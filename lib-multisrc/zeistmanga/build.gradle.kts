plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    api(project(":lib:i18n"))
}

keiyoushi {
    baseVersionCode = 19

    deeplink {
        path("/..*/..*/..*.html")
    }
}
