import java.net.URI
import java.security.MessageDigest

plugins {
    kotlin("jvm") version "2.3.0"
    kotlin("kapt") version "2.3.0" apply false
    id("com.gradleup.shadow") version "8.3.9"
    id("xyz.jpenilla.run-paper") version "2.3.1"
}

group = "com.hacklab.minecraft"
version = "0.6.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc-repo"
    }
    maven("https://jitpack.io") {
        name = "jitpack"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.277-stable")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
    implementation("com.zaxxer:HikariCP:5.1.0")
    implementation("org.xerial:sqlite-jdbc:3.47.1.0")
    implementation("com.mysql:mysql-connector-j:9.1.0")

    // 26.3 互換テスト用
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("io.papermc.paper:paper-api:26.3.build.277-stable")
    testImplementation("com.github.MilkBowl:VaultAPI:1.7.1")
}

// run-paper 2.x が使う Paper ダウンロード API v2 は提供終了したため、サーバー jar は Fill API v3 から自前で取得する
// （run-paper 3.x は Gradle 9 が必要なので、Gradle を上げるまではこの方式）
val paperBuild = "26.3-277"
val paperSha256 = "7b1ede07ecd07adea3b6fa1f6438a4e05c9ad7884306f9f91529e702be66c425"
val paperJar = layout.projectDirectory.file("run/paper-$paperBuild.jar")

val downloadPaper by tasks.registering {
    description = "Download the Paper server jar used by runServer"
    outputs.file(paperJar)
    doLast {
        val target = paperJar.asFile
        if (target.exists()) return@doLast
        target.parentFile.mkdirs()
        val url = "https://fill-data.papermc.io/v1/objects/$paperSha256/paper-$paperBuild.jar"
        URI(url).toURL().openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(target.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != paperSha256) {
            target.delete()
            throw GradleException("Paper jar checksum mismatch: $actual")
        }
    }
}

tasks {
    runServer {
        dependsOn(downloadPaper)
        serverJar(paperJar.asFile)
        minecraftVersion("26.3")
        // skills も同時に読み込んで連携を確認する（先に skills で ./gradlew build しておく）
        pluginJars(fileTree("../skills/build/libs") { include("skills-*-all.jar") })
    }
}

val targetJavaVersion = 25
kotlin {
    jvmToolchain(targetJavaVersion)
}

tasks.build {
    dependsOn("shadowJar")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
    }
}
