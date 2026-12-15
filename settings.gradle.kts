pluginManagement {
    repositories {
        google()
        // Maven Central answers GitHub's shared runners with HTTP 429; on CI read its Google mirror first.
        if (System.getenv("CI") != null) maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Maven Central answers GitHub's shared runners with HTTP 429; on CI read its Google mirror first.
        if (System.getenv("CI") != null) maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "injector"
include(":core", ":app")
