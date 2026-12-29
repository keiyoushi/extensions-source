plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 4

    deeplink {
        path("/seri/..*")
    }
}

dependencies {
    api(project(":lib:ece"))
}
