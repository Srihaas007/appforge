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
    }
}

rootProject.name = "AppForge"

include(":android:app")
include(":android:core:common")
include(":android:core:models")
include(":android:core:filesystem")
include(":android:core:security")
include(":android:feature:projects")
include(":android:feature:builds")
include(":android:feature:installation")
include(":android:compiler:api")
include(":android:compiler:java")
include(":android:compiler:resources")
include(":android:compiler:dex")
include(":android:compiler:packaging")
include(":android:compiler:signing")
include(":android:compiler:java-stubs")
