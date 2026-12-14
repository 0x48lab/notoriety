plugins {
    kotlin("jvm")
    kotlin("kapt")
    id("com.gradleup.shadow")
}

group = "com.hacklab.minecraft.notoriety"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("com.velocitypowered:velocity-api:4.3.1")
    kapt("com.velocitypowered:velocity-api:4.3.1")
    implementation(kotlin("stdlib"))
}

tasks.shadowJar {
    archiveClassifier.set("")
    archiveFileName.set("NotorietyRelay-${project.version}.jar")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

kotlin {
    jvmToolchain(25)
}
