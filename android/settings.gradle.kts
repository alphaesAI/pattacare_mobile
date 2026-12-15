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
    // Modules may not add their own repositories: every library comes from these two.
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "pattacare"

include(":app")
include(":core:designsystem")
include(":core:ui")
include(":core:model")
include(":core:network")
include(":core:data")
include(":core:database")
include(":core:reminders")
include(":feature:signin")
include(":feature:today")
include(":feature:medicines")
include(":feature:readings")
include(":feature:checkin")
