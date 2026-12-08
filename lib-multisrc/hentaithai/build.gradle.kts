plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        // /t<id>: pathPattern has no digit class, and /t..* would also catch /tag- and /top-
        for (digit in 1..9) {
            path("/t$digit.*")
        }
    }
}
