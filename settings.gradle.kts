pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral(); if (providers.gradleProperty("goblinEnginePilot").orNull == "true") { exclusiveContent { forRepository { maven { url = uri("https://maven.pkg.github.com/robinv87/goblinengine"); credentials { username = providers.environmentVariable("GOBLINENGINE_USER").orNull; password = providers.environmentVariable("GOBLINENGINE_TOKEN").orNull } } }; filter { includeGroup("com.goblinengine") } } } } }
rootProject.name = "GoblinReader"
include(":app")
