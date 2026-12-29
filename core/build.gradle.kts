plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = false
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
}

/** Replay a diagnostic CSV on the desktop: gradlew :core:replay --args="rec.csv [params.json]" */
tasks.register<JavaExec>("replay") {
    group = "verification"
    description = "Replays a sensor recording through the detectors and prints the result."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.justreps.core.replay.ReplayCliKt")
    workingDir = rootProject.projectDir
}
