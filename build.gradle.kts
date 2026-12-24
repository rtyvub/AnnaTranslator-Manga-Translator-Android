plugins {
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.0" apply false
    id("com.google.devtools.ksp") version "2.0.0-1.0.24" apply false
}

tasks.register<Exec>("snapshotBackup") {
    group = "backup"
    description = "Saves a timestamped source ZIP and built APK snapshot under releases/"
    val labelProp = (project.findProperty("snapshotLabel") as? String)?.trim().orEmpty().ifBlank { "manual" }
    val skipApks = (project.findProperty("skipApks") as? String)?.equals("true", ignoreCase = true) == true
    val cmdArgs = mutableListOf(
        "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", file("scripts/save_snapshot.ps1").absolutePath,
        "-Label", labelProp
    )
    if (skipApks) cmdArgs.add("-SkipApks")
    commandLine(cmdArgs)
}
