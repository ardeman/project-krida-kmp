// Standalone build, so the JavaScript target never reaches the apps' Gradle project.
pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement {
    // Kotlin/JS adds its own repositories for Node.js.
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories { mavenCentral() }
}
rootProject.name = "krida-server-host"
