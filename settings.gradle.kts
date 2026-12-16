pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // JitPack is used for the SESAME SDK only, and nothing else may come from it.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeModule("com.github.CANDY-HOUSE", "SesameSDK_Android_with_DemoApp") }
        }
    }
}

rootProject.name = "ble-lock-relay"
include(":protocol")
include(":relay")
include(":devclient")
include(":controller")
