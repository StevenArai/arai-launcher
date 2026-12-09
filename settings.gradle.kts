// Aliyun mirrors are fast locally but unreliable (5xx) from GitHub-hosted runners,
// so CI sets GRADLE_CHINA_MIRRORS=false and resolves from the upstream repositories.
pluginManagement {
  val useChinaMirrors = System.getenv("GRADLE_CHINA_MIRRORS")?.lowercase() != "false"
  repositories {
    if (useChinaMirrors) {
      maven { url = uri("https://maven.aliyun.com/repository/google") }
      maven { url = uri("https://maven.aliyun.com/repository/central") }
      maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
    }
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

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  val useChinaMirrors = System.getenv("GRADLE_CHINA_MIRRORS")?.lowercase() != "false"
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    if (useChinaMirrors) {
      maven { url = uri("https://maven.aliyun.com/repository/google") }
      maven { url = uri("https://maven.aliyun.com/repository/central") }
    }
    google()
    mavenCentral()
  }
}

rootProject.name = "Arai Launcher"

include(":app")
