import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Development-only command line client for the Mac. Status and lock only: it cannot unlock.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

application {
    mainClass.set("io.github.blelockrelay.devclient.MainKt")
    applicationName = "devclient"
}

dependencies {
    implementation(project(":protocol"))
}
