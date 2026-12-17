pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io") // tempat artifact com.quickbirdstudios:opencv di-host
    }
}

rootProject.name = "ChessMasterAI"
include(":app")
