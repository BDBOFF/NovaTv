pluginManagement {
    repositories { maven("https://maven-central.storage-download.googleapis.com/maven2/"); gradlePluginPortal(); mavenCentral(); google() }
}
dependencyResolutionManagement {
    // Miroir de Maven Central d'abord : l'original limite parfois les machines de GitHub
    repositories { maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral(); google() }
}
rootProject.name = "SamothTV-iPhone"
