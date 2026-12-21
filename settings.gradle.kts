pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
    mavenCentral()
  }
}

rootProject.name = "NexoCut"

include(
  ":app",
  ":core:model",
  ":core:common",
  ":core:native-engine",
  ":core:media-android",
  ":core:ui",
  ":feature:studio:api",
  ":feature:studio:impl",
  ":feature:videosplitter:api",
  ":feature:videosplitter:impl",
  ":feature:audiostudio:api",
  ":feature:audiostudio:impl",
  ":feature:exportqueue:api",
  ":feature:exportqueue:impl",
  ":feature:presets:api",
  ":feature:presets:impl",
  ":feature:settings:api",
  ":feature:settings:impl",
  ":feature:merge:api",
  ":feature:merge:impl",
  ":feature:compress:api",
  ":feature:compress:impl"
)
