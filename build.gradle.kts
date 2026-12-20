plugins {
    id("com.github.ElytraServers.elytra-conventions") version "v1.1.1"
    id("com.gtnewhorizons.gtnhconvention")
}

minecraft {
    extraRunJvmArguments.add("-Xmx6G")
}

// Keep the read-only guest filesystem independent of the host filesystem and of jar directory entries.
val oc2Scripts by tasks.registering(Zip::class) {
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
