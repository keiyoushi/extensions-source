plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 3

    deeplink {
        path("/seri/..*")
    }
}

dependencies {
    api(project(":lib:ece"))
}
