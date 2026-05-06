import org.gradle.jvm.tasks.Jar
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.compile.JavaCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(25)

    compilerOptions {
        // Keep runtime-compatible bytecode for the bundled/IDE Java runtime used by :app:run.
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.datastax.driver)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.content.neg)
    implementation(libs.ktor.json)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.jdk8)
    implementation(libs.serialization.json)

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

compose.desktop {
    application {
        mainClass = "MainKt"
    }
}

tasks.register<Exec>("packageAppImage") {
    dependsOn(tasks.named("jar"))

    doFirst {
        val jarTask = tasks.named<Jar>("jar").get()
        val jarName = jarTask.archiveFile.get().asFile.name
        val libsDir = layout.buildDirectory.dir("libs").get().asFile.absolutePath
        val distDir = layout.buildDirectory.dir("dist").get().asFile.absolutePath

        commandLine(
            "jpackage",
            "--type", "app-image",
            "--name", "casmon",
            "--input", libsDir,
            "--main-jar", jarName,
            "--main-class", "MainKt",
            "--dest", distDir
        )
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

tasks.withType<JavaExec>().configureEach {
    val skikoDir = project.layout.projectDirectory.dir(".skiko-data").asFile.absolutePath
    val tmpDir = project.layout.buildDirectory.dir("tmp").get().asFile.absolutePath
    systemProperty("skiko.data.path", skikoDir)
    systemProperty("java.io.tmpdir", tmpDir)
}

tasks.test {
    useJUnitPlatform()
    systemProperty(
        "casmon.liveCql",
        providers.gradleProperty("casmonLiveCql").orNull ?: "false"
    )
    systemProperty(
        "casmon.liveCqlHosts",
        providers.gradleProperty("casmonLiveCqlHosts").orNull ?: ""
    )
    systemProperty(
        "casmon.liveCqlPorts",
        providers.gradleProperty("casmonLiveCqlPorts").orNull ?: ""
    )
    systemProperty(
        "casmon.cql.username",
        providers.gradleProperty("casmonLiveCqlUsername").orNull ?: ""
    )
    systemProperty(
        "casmon.cql.password",
        providers.gradleProperty("casmonLiveCqlPassword").orNull ?: ""
    )
    systemProperty(
        "casmon.liveCqlStrict",
        providers.gradleProperty("casmonLiveCqlStrict").orNull ?: "false"
    )
    systemProperty(
        "casmon.liveJmx",
        providers.gradleProperty("casmonLiveJmx").orNull ?: "false"
    )
    systemProperty(
        "casmon.liveJmxHosts",
        providers.gradleProperty("casmonLiveJmxHosts").orNull ?: ""
    )
    systemProperty(
        "casmon.liveJmxPorts",
        providers.gradleProperty("casmonLiveJmxPorts").orNull ?: ""
    )
    systemProperty(
        "casmon.liveJmxStrict",
        providers.gradleProperty("casmonLiveJmxStrict").orNull ?: "false"
    )
    systemProperty(
        "casmon.jmx.username",
        providers.gradleProperty("casmonJmxUsername").orNull ?: ""
    )
    systemProperty(
        "casmon.jmx.password",
        providers.gradleProperty("casmonJmxPassword").orNull ?: ""
    )
    systemProperty(
        "casmon.liveLoki",
        providers.gradleProperty("casmonLiveLoki").orNull ?: "false"
    )
    systemProperty(
        "casmon.liveLokiUrl",
        providers.gradleProperty("casmonLiveLokiUrl").orNull ?: "http://127.0.0.1:3100"
    )
    systemProperty(
        "casmon.liveLokiStrict",
        providers.gradleProperty("casmonLiveLokiStrict").orNull ?: "false"
    )
}
