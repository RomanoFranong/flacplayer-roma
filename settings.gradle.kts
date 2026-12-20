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
rootProject.name = "flacplayer"
include(":app", ":ui:wheel", ":ui:screen", ":core:library", ":core:playback", ":core:signalpath", ":core:torrent", ":core:spotify", ":core:transfer")
include(":probe") // Throwaway milestone 0 feasibility app; safe to delete.
