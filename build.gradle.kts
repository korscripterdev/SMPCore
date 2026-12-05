plugins {
    java
}

val paperVersion = "26.2.build.135-stable"
val sqliteVersion = "3.54.1.0"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io") {
        content { includeGroup("com.github.MilkBowl") }
    }
    maven("https://repo.extendedclip.com/releases/") {
        content { includeGroup("me.clip") }
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("org.xerial:sqlite-jdbc:$sqliteVersion")
    // Vault is optional; its classes are only touched after checking that it is installed
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }
    testImplementation("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }
    // PlaceholderAPI is optional in the same way
    compileOnly("me.clip:placeholderapi:2.12.3") { isTransitive = false }
    // LuckPerms is optional in the same way
    compileOnly("net.luckperms:api:5.4")
    // provided by the server; used for the per-player pause screen menu
    compileOnly("io.netty:netty-transport:4.2.15.Final")

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("org.xerial:sqlite-jdbc:$sqliteVersion")
    testImplementation("io.netty:netty-transport:4.2.15.Final")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}

tasks.processResources {
    val props = mapOf(
        "version" to project.version,
        "sqliteVersion" to sqliteVersion,
    )
    inputs.properties(props)
    filesMatching("paper-plugin.yml") {
        expand(props)
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("smpcore.resources", layout.projectDirectory.dir("src/main/resources").asFile.absolutePath)
}

tasks.jar {
    archiveFileName.set("SMPCore-${project.version}.jar")
    from("LICENSE")
}
