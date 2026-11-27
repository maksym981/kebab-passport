import java.security.MessageDigest

plugins {
    java
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

group = "net.kebabrepublic"

val paperVersion = "26.3.build.263-stable"
val minecraftVersion = "26.3"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:7.0.21")
    compileOnly("net.luckperms:api:5.5")
    // Paper ships the SQLite JDBC driver (org.xerial:sqlite-jdbc 3.49.1.0) on the server classpath.
    compileOnly("org.xerial:sqlite-jdbc:3.49.1.0")

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("org.xerial:sqlite-jdbc:3.49.1.0")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") { expand(props) }
}

tasks.jar {
    archiveFileName.set("KebabPassport-${project.version}.jar")
}

val resourcePackZip by tasks.registering(Zip::class) {
    group = "build"
    description = "Packs resourcepack/ into a client resource pack zip."
    from(layout.projectDirectory.dir("resourcepack"))
    archiveFileName.set("KebabPassport-pack-${project.version}.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    // Stable output so the SHA-1 only changes when the pack content changes.
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    doLast {
        val zip = archiveFile.get().asFile
        val sha1 = MessageDigest.getInstance("SHA-1").digest(zip.readBytes())
            .joinToString("") { "%02x".format(it) }
        File(zip.parentFile, zip.name + ".sha1").writeText(sha1 + "\n")
        logger.lifecycle("Resource pack: ${zip.name}  sha1=$sha1")
    }
}

tasks.assemble { dependsOn(resourcePackZip) }

tasks.runServer {
    minecraftVersion(minecraftVersion)
    jvmArgs("-Dcom.mojang.eula.agree=true")
    downloadPlugins {
        modrinth("worldguard", "7.0.21")
        modrinth("worldedit", "7.4.6")
        modrinth("luckperms", "v5.5.71-bukkit")
    }
}
