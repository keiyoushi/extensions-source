plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 5

    deeplink {
        path("/read/..*")
        path("/manga/..*")
        path("/raw-manga/..*")
    }
}
