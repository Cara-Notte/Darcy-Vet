plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
    kotlin("plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.11.1"
    application
}

version = "0.3.2"

repositories {
    mavenCentral()
    google()
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("darcy.veterinary.MainKt")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    runtimeOnly("org.xerial:sqlite-jdbc:3.46.1.0")
    runtimeOnly("org.slf4j:slf4j-nop:1.7.36")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
}

// The app reads its own version from this file, so it is only written here.
tasks.processResources {
    val appVersion = version.toString()
    inputs.property("version", appVersion)
    filesMatching("darcy-version.properties") { expand("version" to appVersion) }
}

tasks.test {
    useJUnitPlatform()
    // Gallery tests compare full-resolution frames and also allocate native Skia surfaces.
    maxHeapSize = "1536m"
    forkEvery = 30L // Release accumulated rendering state between batches of test classes.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
}

// Passes -Ddarcy.data.dir on to the app, which otherwise uses the data folder.
fun JavaExec.forwardDataDirectory() {
    providers.systemProperty("darcy.data.dir").orNull?.let { systemProperty("darcy.data.dir", it) }
}

tasks.named<JavaExec>("run") {
    standardInput = System.`in`
    forwardDataDirectory()
}

tasks.register<JavaExec>("runDesktop") {
    group = "application"
    description = "Run the Darcy Vet desktop app."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("darcy.veterinary.presentation.desktop.DesktopMainKt")
    forwardDataDirectory()
}

tasks.register<Sync>("windowsInput") {
    dependsOn(tasks.jar)
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("windows/input"))
}
