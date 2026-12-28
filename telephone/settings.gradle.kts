pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "depano-telephone"

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":verification", ":essai", ":application", ":commun", ":proche")
