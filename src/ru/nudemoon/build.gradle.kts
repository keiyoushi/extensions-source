import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nude-Moon"
    versionCode = 34
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl {
            custom("https://nude-moon.org")
        }
        lang = "ru"
    }

    deeplink {
        // Only manga links start with a digit
        for (digit in 1..9) {
            path("/$digit.*-..*")
        }
    }
}
