// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
}

tasks.register<Exec>("ensureBackendReady") {
    group = "retailhigh"
    description = "Ensures PostgreSQL 16 (5433) and Retailhigh backend (8082) are healthy before Android launch."
    workingDir = rootDir
    commandLine("bash", file("scripts/retailhigh-backend.sh").absolutePath, "start")
    outputs.upToDateWhen { false }
}