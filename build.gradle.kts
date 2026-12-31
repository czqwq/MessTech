import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

plugins {
    // The GTNH convention applies dependencies.gradle during plugin application.
    id("com.messthings.messcollection") version "1.0.1"
    id("com.gtnewhorizons.gtnhconvention")
}

minecraft {
    extraRunJvmArguments.add("-Xmx6G")
}

// Keep the read-only guest filesystem independent of the host filesystem and of jar directory entries.
val oc2Scripts = tasks.register<Zip>("oc2Scripts") {
    from("src/main/resources/assets/oc2/scripts")
    exclude("**/__pycache__/**", "**/*.pyc", "**/*.pyo")
    archiveFileName.set("scripts.zip")
    destinationDirectory.set(layout.buildDirectory.dir("oc2"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.processResources {
    exclude("assets/oc2/scripts/**")
    from(oc2Scripts) { into("assets/oc2") }
}

// Preserve the upstream Mixin refmap and the exact MCP/SRG bytecode of each release artifact.
// MessTech supplies the early switch and the FML container in place of the standalone entry points.
val heightLib = layout.projectDirectory.dir("libs/extendedheight")
val heightDev = heightLib.file("extendedheight-1.1.4-dev.jar")
val heightRelease = heightLib.file("extendedheight-1.1.4.jar")
val heightExcludes = listOf(
    "io/github/extendedheight/ExtendedHeightMod.class",
    "io/github/extendedheight/core/EhLoadingPlugin.class",
    "io/github/extendedheight/mixins/early/MixinChunkProviderServerLayout.class",
    "io/github/extendedheight/mixins/early/MixinWorld.class"
)

tasks.jar {
    from(zipTree(heightDev)) {
        include("io/github/extendedheight/**", "assets/extendedheight/**", "mixins.extendedheight*.json")
        exclude(heightExcludes)
    }
    from(heightLib) {
        include("COPYING*", "*-sources.jar", "NOTICE.md")
        into("META-INF/extendedheight")
    }
    from("src/main/java") {
        include("io/github/extendedheight/**/*.java", "com/MessTech/asm/HeightLoadingPlugin.java",
            "com/MessTech/init/MTWorldHeight.java", "com/MessTech/init/MTHeight*.java",
            "com/MessTech/common/mixin/early/*Height*.java")
        into("META-INF/extendedheight/integration")
    }
}

tasks.named("reobfJar") {
    inputs.file(heightRelease)
    val source = heightRelease.asFile
    val omitted = heightExcludes
    doLast {
        val target = outputs.files.files.single { it.extension == "jar" }
        FileSystems.newFileSystem(target.toPath(), emptyMap<String, String>()).use { jar ->
            ZipFile(source).use { upstream ->
                for (entry in upstream.entries()) {
                    val name = entry.name
                    if (entry.isDirectory || name in omitted || !name.startsWith("io/github/extendedheight/")) continue
                    val dest = jar.getPath(name)
                    check(Files.exists(dest)) { "Missing embedded class: $name" }
                    upstream.getInputStream(entry).use { Files.copy(it, dest, StandardCopyOption.REPLACE_EXISTING) }
                }
            }
        }
    }
}
