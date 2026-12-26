pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "my-launcher"
include(":app")
include(":camera")
include(":sanka")
include(":letra")
include(":roll")
include(":gasto")
include(":cuerda")
include(":suma")
include(":cuenta")
include(":foco")
include(":forma")
