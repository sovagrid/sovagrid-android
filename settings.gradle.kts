/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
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

rootProject.name = "SovaGridAndroid"
include(":app", ":ssh-core")
