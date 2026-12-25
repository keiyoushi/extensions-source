plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/manga/..*")
    }
}

dependencies {
    api(project(":lib:aessiv"))
    api(project(":lib:ece"))
}
