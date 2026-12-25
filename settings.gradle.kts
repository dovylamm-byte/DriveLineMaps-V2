pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") // usb-serial-for-android (USB TPMS receiver)
    }
}
rootProject.name = "DrivelineMaps"
include(":app")
include(":packtool")
