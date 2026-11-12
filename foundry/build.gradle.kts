plugins {
    id("net.fabricmc.fabric-loom") version "1.17-SNAPSHOT"
    `java-library`
}

version = "0.1.0"
group = "foundry"
base { archivesName = "MrPinoys_Foundry" }
repositories {
    mavenLocal()
    maven("https://maven.nucleoid.xyz") { name = "Nucleoid" }
    maven("https://repo.opencollab.dev/main") { name = "OpenCollab" }
}
dependencies {
    minecraft("com.mojang:minecraft:26.3")
    implementation("net.fabricmc:fabric-loader:0.19.5")
    implementation("net.fabricmc.fabric-api:fabric-api:0.165.0+26.3")
    // The server ships polymer-bundled; compile against it, never shade it.
    implementation("eu.pb4:polymer-bundled:0.18.5+26.3")
    // Worn slots for trinkets (Patbox's Trinkets Updated). Foundry starts without it, so it is never shaded into the jar.
    // The Forge's chest menu. Charter and Currency bundle this same version on the server; Fabric keeps one copy.
    implementation("eu.pb4:sgui:2.2.1+26.3")
    include("eu.pb4:sgui:2.2.1+26.3")
    implementation("eu.pb4:trinkets:4.2.1+26.3")
    // Geyser's API, for the race looks in Bedrock players' skins (GeyserSkins). The server ships Geyser; compile only.
    compileOnly("org.geysermc.geyser:api:2.12.1-SNAPSHOT")
}
java {
    withSourcesJar()
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}
tasks.withType<JavaCompile>().configureEach {
    options.release = 25
    options.encoding = "UTF-8"
}
tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") { expand("version" to project.version) }
}
fabricApi.configureTests {
    createSourceSet = true
    modId = "foundry-gametest"
    enableGameTests = true
    enableClientGameTests = false
}
// Gametests load the sample content so they can assert on real registrations.
loom.runs.named("gameTest") {
    property("foundry.content", file("examples/content").absolutePath)
    property("foundry.assets", file("examples/assets").absolutePath)
}
// Optional: run the gametests against the real Incendium (a data only mod), for IncendiumRealGameTest.
// -PincendiumTestJar=<path to Incendium_26.3_*.jar>. The small stand ins under data/incendium are left out then, so
// they do not shadow Incendium's own functions and tables.
providers.gradleProperty("incendiumTestJar").orNull?.let { jar ->
    loom.runs.named("gameTest") {
        property("fabric.addMods", file(jar).absolutePath)
        property("foundry.incendiumReal", "true")
    }
    tasks.named<ProcessResources>("processGametestResources") {
        exclude("data/incendium/**")
    }
}
// Pure JDK tests: foundry.core has no Minecraft imports, so these run without a server.
tasks.register<JavaExec>("coreTest") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "foundry.CoreSuite"
}
tasks.test {
    dependsOn("coreTest")
    failOnNoDiscoveredTests = false
}
tasks.register<Copy>("dist") {
    dependsOn("jar")
    from(layout.buildDirectory.dir("libs"))
    into(rootProject.projectDir.parentFile.resolve("dist"))
    exclude("*-sources.jar")
}
