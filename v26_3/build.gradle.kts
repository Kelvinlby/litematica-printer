import org.gradle.api.tasks.Optional
import org.gradle.jvm.toolchain.JavaLanguageVersion
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import groovy.json.JsonOutput

plugins {
    id("maven-publish")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
    withSourcesJar()
}

val archives_base_name: String by project
val minecraft_version: String by project
val loader_version: String by project
val mod_version: String by project

/**
 * Verify/download the pinned Litematica and MaLiLib releases. Minecraft 26.x is
 * not obfuscated, so the released JARs are used directly for compilation and
 * regression checks; nothing is remapped.
 */
abstract class PrepareNativeDependencies : DefaultTask() {
    @get:Input abstract val releaseNames: ListProperty<String>
    @get:Input abstract val releaseUrls: ListProperty<String>
    @get:Input abstract val releaseSha256: ListProperty<String>
    @get:Input abstract val releaseSha512: ListProperty<String>
    @get:Input abstract val downloadsAllowed: Property<Boolean>

    @get:Optional @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val litematicaJar: RegularFileProperty
    @get:Optional @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val malilibJar: RegularFileProperty
    @get:OutputDirectory abstract val originalsDirectory: DirectoryProperty

    private fun hash(file: File, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun verify(file: File, index: Int) {
        check(hash(file, "SHA-256") == releaseSha256.get()[index]
            && hash(file, "SHA-512") == releaseSha512.get()[index]) {
            "Unexpected dependency hash: ${file.name}. Use the pinned release in build.gradle.kts."
        }
    }

    @TaskAction
    fun prepare() {
        val originals = originalsDirectory.get().asFile.apply { mkdirs() }
        val supplied = listOf(litematicaJar.orNull?.asFile, malilibJar.orNull?.asFile)
        releaseNames.get().forEachIndexed { index, name ->
            val destination = originals.resolve(name)
            val local = supplied[index]
            if (local != null) {
                verify(local, index)
                if (local.canonicalFile != destination.canonicalFile) {
                    Files.copy(local.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } else if (!destination.isFile) {
                check(downloadsAllowed.get()) {
                    "Missing $name in offline mode. Supply -PlitematicaJar=<original.jar> and -PmalilibJar=<original.jar>, or prepare once online."
                }
                val temporary = Files.createTempFile(originals.toPath(), "download-", ".jar")
                try {
                    logger.lifecycle("Downloading pinned dependency: $name")
                    val connection = URI(releaseUrls.get()[index]).toURL().openConnection().apply {
                        connectTimeout = 30_000
                        readTimeout = 60_000
                        setRequestProperty("User-Agent", "Litematica-Printer-build/26.3")
                    }
                    connection.getInputStream().use { input ->
                        Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING)
                    }
                    verify(temporary.toFile(), index)
                    Files.move(temporary, destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(temporary)
                }
            }
            verify(destination, index)
        }
    }
}

val prepareNativeDependencies by tasks.registering(PrepareNativeDependencies::class) {
    group = "build setup"
    description = "Verify/download the pinned Litematica and MaLiLib releases."
    releaseNames.set(listOf("litematica-fabric-26.3-0.29.2.jar", "malilib-fabric-26.3-0.30.3.jar"))
    releaseUrls.set(listOf(
        "https://cdn.modrinth.com/data/bEpr0Arc/versions/wY6SgUwn/litematica-fabric-26.3-0.29.2.jar",
        "https://cdn.modrinth.com/data/GcWjdA9I/versions/231JjEDd/malilib-fabric-26.3-0.30.3.jar"
    ))
    releaseSha256.set(listOf(
        "3e7978507d33fe1ea0c7a6fe41140dae122e510e91699034f5add49451b228f2",
        "d98ab4dc97d76b0f37124edc450db9e0f81bfec079b5567fcae4af6fe09de69c"
    ))
    releaseSha512.set(listOf(
        "5ff1731106db5f580eccd3a76d4b235da7887566f4dc3dee7965de0c11baf3f6086f18626d8069c42cff4c290c4252cf8becdb6e8a0773b367235a0724dc7f65",
        "0def7164b31101df800011c57a2c97a8fd86c757543b60889d68ae26f28718ba61d6050d33977784bba8dd39d5c1294272822652d8baa9cb72a7aa4d80d03702"
    ))
    downloadsAllowed.set(!gradle.startParameter.isOffline)
    providers.gradleProperty("litematicaJar").orNull?.let { litematicaJar.set(file(it)) }
    providers.gradleProperty("malilibJar").orNull?.let { malilibJar.set(file(it)) }
    originalsDirectory.set(layout.buildDirectory.dir("native-dependencies/original"))
}

val masaRuntime = files(prepareNativeDependencies.map { task ->
    task.releaseNames.get().map { name -> task.originalsDirectory.file(name).get().asFile }
}).builtBy(prepareNativeDependencies)

dependencies {
    minecraft("com.mojang:minecraft:$minecraft_version")
    implementation("net.fabricmc:fabric-loader:$loader_version")
    // End users install the original dependency releases. Never nest them.
    compileOnly(masaRuntime)
    testImplementation(masaRuntime)
}

/** Bind release artifacts to the exact source and build inputs they contain. */
abstract class GenerateNativeSourceManifest : DefaultTask() {
    @get:Internal abstract val sourceRoot: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceInputs: ConfigurableFileCollection
    @get:OutputFile abstract val manifestFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val root = sourceRoot.get().asFile.canonicalFile.toPath()
        val hashes = sourceInputs.files.associate { source ->
            val path = source.canonicalFile.toPath()
            check(path.startsWith(root) && source.isFile) {
                "Source manifest input must be a repository file: ${source.name}"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            source.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            root.relativize(path).toString().replace(File.separatorChar, '/') to
                HexFormat.of().formatHex(digest.digest())
        }.toSortedMap()
        val manifest = linkedMapOf("schemaVersion" to 1, "algorithm" to "SHA-256", "files" to hashes)
        val destination = manifestFile.get().asFile
        destination.parentFile.mkdirs()
        destination.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n", Charsets.UTF_8)
    }
}

val generateNativeSourceManifest by tasks.registering(GenerateNativeSourceManifest::class) {
    group = "build"
    description = "Record source/build input hashes in both native release artifacts."
    sourceRoot.set(rootProject.layout.projectDirectory)
    sourceInputs.from(fileTree("src/main"), fileTree("src/test"))
    sourceInputs.from(file("build.gradle.kts"), file("gradle.properties"))
    sourceInputs.from(listOf(
        "build.gradle.kts", "settings.gradle", "gradle.properties", "gradlew", "gradlew.bat",
        "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
        "LICENSE.md"
    ).map { rootProject.file(it) })
    manifestFile.set(layout.buildDirectory.file("generated/source-manifest/printer-build-source.json"))
}

tasks.withType<ProcessResources> {
    inputs.property("version", mod_version)
    filesMatching("fabric.mod.json") { expand(mapOf("version" to mod_version)) }
}
tasks.named<ProcessResources>("processResources") {
    dependsOn(generateNativeSourceManifest)
    from(generateNativeSourceManifest.flatMap { it.manifestFile })
}
tasks.named<Jar>("sourcesJar") {
    dependsOn(generateNativeSourceManifest)
    from(generateNativeSourceManifest.flatMap { it.manifestFile })
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE.md"))
}
tasks.named<Jar>("jar") {
    archiveFileName.set("$archives_base_name-$mod_version-mc$minecraft_version.jar")
}
tasks.named<Jar>("sourcesJar") {
    archiveFileName.set("$archives_base_name-$mod_version-mc$minecraft_version-sources.jar")
}

loom {
    accessWidenerPath = file("src/main/resources/litematica-printer.classtweaker")
}

// Minecraft requires Fabric's package access fixes and production mixins.
val nativeRegression by tasks.registering(JavaExec::class) {
    group = "verification"
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    mainClass = "me.aleksilassila.litematica.printer.v26_3.NativeRegressionLauncher"
    systemProperty("fabric.development", "true")
    systemProperty("fabric.unitTest", "true")
    systemProperty("fabric.classPathGroups", sourceSets.main.get().output.files.joinToString(File.pathSeparator))
    workingDir = layout.buildDirectory.dir("native-regression-real").get().asFile
    doFirst {
        workingDir.mkdirs()
        classpath = classpath.filter { it.exists() }
    }
}
tasks.test {
    enabled = false
    dependsOn(nativeRegression)
}
tasks.check { dependsOn(nativeRegression) }
