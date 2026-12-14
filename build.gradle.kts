import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.21" // rester en 2.1.x : 2.2+ ne sait plus cibler l'API Kotlin 1.9 des IDE 2024.2 (since-build 242)
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "net.mansuydejean"
version = "1.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

val commonmarkVersion = "0.33.0"

dependencies {
    intellijPlatform {
        // IDE utilisé pour compiler et pour `runIde` : la plus ancienne version supportée (sinceBuild),
        // pour ne pas utiliser par mégarde une API absente des IDE plus anciens.
        // Le plugin ne dépend que de la plateforme : il marche dans PhpStorm, WebStorm, etc.
        intellijIdeaCommunity("2024.2.4")
    }

    implementation("org.commonmark:commonmark:$commonmarkVersion")
    implementation("org.commonmark:commonmark-ext-gfm-tables:$commonmarkVersion")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:$commonmarkVersion")
    implementation("org.commonmark:commonmark-ext-task-list-items:$commonmarkVersion")
    implementation("org.commonmark:commonmark-ext-autolink:$commonmarkVersion")
    implementation("org.commonmark:commonmark-ext-yaml-front-matter:$commonmarkVersion")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // La stdlib Kotlin est fournie par l'IDE (API Kotlin 1.9 pour since-build 242) :
        // on interdit les API Kotlin plus récentes que celles disponibles à l'exécution.
        apiVersion = KotlinVersion.KOTLIN_1_9
        languageVersion = KotlinVersion.KOTLIN_2_0
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "242"
            untilBuild = provider { null } // pas de borne haute
        }
    }

    // ./gradlew verifyPlugin : contrôle de compatibilité binaire (JetBrains Plugin Verifier)
    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdeaCommunity, "2024.2.4") // plus ancienne version supportée
            create(IntelliJPlatformType.IntellijIdea, "2026.3.1")          // dernière IntelliJ IDEA
            create(IntelliJPlatformType.PhpStorm, "2026.3.1")              // dernière PhpStorm
        }
    }

    // ./gradlew signPlugin / publishPlugin : secrets lus dans l'environnement, jamais dans le dépôt
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }

    buildSearchableOptions = false
}

// ./gradlew runPhpStorm : lance un PhpStorm récent avec le plugin. verifyPlugin ne contrôle que la
// présence des classes dans l'IDE, pas leur visibilité depuis le plugin (cf. module JCEF en 2026.3) :
// tester aussi dans un vrai IDE récent.
intellijPlatformTesting {
    runIde {
        register("runPhpStorm") {
            type = IntelliJPlatformType.PhpStorm
            version = "2026.3.1"
        }
    }
}
