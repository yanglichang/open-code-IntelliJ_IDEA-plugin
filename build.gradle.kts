plugins {
    id("org.jetbrains.kotlin.jvm") version "2.1.20"
    id("org.jetbrains.intellij.platform") version "2.3.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.1.20"
}

group = "com.github.opencode.intellij"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        create("IC", "2024.3")
    }

    implementation("io.ktor:ktor-client-okhttp:3.1.1") {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core-jvm")
    }
    implementation("io.ktor:ktor-client-content-negotiation:3.1.1") {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core-jvm")
    }
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.1.1") {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core-jvm")
    }
}

kotlin {
    jvmToolchain(21)
}

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "243"
            untilBuild = ""
        }

        name = "OpenCode"
        id = "com.github.opencode.intellij"
        vendor {
            name = "OpenCode"
            url = "https://opencode.ai"
        }
        description = "AI coding agent — use OpenCode directly in JetBrains IDEs"
        changeNotes = ""
        version = "${project.version}"
    }

    publishing {
        token.set(System.getenv("PUBLISH_TOKEN"))
    }
}
