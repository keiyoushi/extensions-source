plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 2

    deeplink {
        path("/manga/..*")
    }
}

dependencies {
    api(project(":lib:aessiv"))
    api(project(":lib:ece"))
}
