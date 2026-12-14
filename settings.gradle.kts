plugins {
    // Télécharge automatiquement le JDK demandé par jvmToolchain() s'il n'est pas installé
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "md-preview-window"
