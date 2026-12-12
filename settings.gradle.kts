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
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        /*
         * JitPack：PrismalAGSL（Compose 原生液态玻璃）只在这里发布，不在 Maven Central。
         * 限定 group 避免 JitPack 代理所有请求导致解析变慢。
         */
        maven {
            url = uri("https://jitpack.io")
            content { includeGroupByRegex("com\\.github\\.styropyr0.*") }
        }
    }
}

rootProject.name = "xust-helper"
include(":app")
