import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val bundleBuild = providers.gradleProperty("bundleBuild").orNull == "true"
val upgradeBaseline = providers.gradleProperty("upgradeBaseline").orNull == "true"
if (bundleBuild) {
    // Keep the single-output resource pipeline separate from split APK intermediates.
    layout.buildDirectory.set(layout.projectDirectory.dir("build/bundle"))
}

android {
    namespace = "xyz.kalalokia.texto"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "xyz.kalalokia.texto"
        minSdk = 26
        targetSdk = 35
        versionCode = if (upgradeBaseline) 1 else 3
        versionName = if (upgradeBaseline) "1.0.0-rc1" else "1.0.1-beta.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }
    }

    buildTypes {
        release {
            if (bundleBuild) {
                vcsInfo { include = false }
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // Use production optimizations with a separate sandbox and a local test key.
        create("device") {
            initWith(getByName("release"))
            applicationIdSuffix = ".device"
            versionNameSuffix = "-device"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        debug {
            isMinifyEnabled = false
        }
    }

    splits {
        abi {
            // With optimized shrinking, AGP needs one resource archive for bundleRelease.
            isEnable = !bundleBuild
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // Older builds generated libraries here. Never merge those into a variant.
    sourceSets.getByName("main").jniLibs.setSrcDirs(emptyList<String>())
}

val cargoNdkBuild = tasks.register("cargoNdkBuild") {
    description = "Build the native libraries for all Android build types"
}

for (variant in listOf("debug", "release", "device")) {
    val optimized = variant != "debug" || providers.gradleProperty("optimizedRust").orNull == "true"
    val profile = if (optimized) "release" else "debug"
    val output = layout.buildDirectory.dir("generated/rust/$variant/jniLibs")
    val core = file("../core-rs")
    val ndk = System.getenv("ANDROID_NDK_HOME") ?: System.getenv("NDK_HOME")
        ?: "${android.sdkDirectory.absolutePath}/ndk/${android.ndkVersion}"
    val buildNative = tasks.register("cargoNdk${variant.replaceFirstChar { it.uppercase() }}") {
        inputs.property("profile", profile)
        inputs.property("ndk", ndk)
        inputs.dir(core.resolve("src"))
        inputs.files(core.resolve("Cargo.toml"), core.resolve("Cargo.lock"))
        outputs.dir(output)
        doLast {
            val cargoPath = System.getenv("HOME") + "/.cargo/bin"
            val targets = mapOf("arm64-v8a" to "aarch64-linux-android", "x86_64" to "x86_64-linux-android")
            for ((abi, target) in targets) {
                val cmd = mutableListOf("$cargoPath/cargo", "ndk", "-t", abi, "build", "--locked")
                if (optimized) cmd.add("--release")
                val process = ProcessBuilder(cmd).directory(core).apply {
                    environment()["ANDROID_NDK_HOME"] = ndk
                    environment()["CARGO_TARGET_DIR"] = core.resolve("target").absolutePath
                    environment()["PATH"] = "$cargoPath:${environment()["PATH"]}"
                }.inheritIO().start()
                if (process.waitFor() != 0) throw GradleException("cargo-ndk failed for $abi ($profile)")

                // A cached Cargo build can be older than the previously packaged
                // binary. Always copy from the exact target and profile requested.
                val library = core.resolve("target/$target/$profile/libeditor_core.so")
                library.copyTo(output.get().file("$abi/libeditor_core.so").asFile, overwrite = true)
            }
        }
    }
    android.sourceSets.getByName(variant).jniLibs.srcDir(output)
    tasks.matching { it.name == "pre${variant.replaceFirstChar { it.uppercase() }}Build" }.configureEach {
        dependsOn(buildNative)
    }
    cargoNdkBuild.configure { dependsOn(buildNative) }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

// Explicit release check. Keep dependency resolution and Cargo out of Settings startup.
tasks.register("verifyNotices") {
    group = "verification"
    description = "Compare offline notices with the release classpath, native crates and bundled Mermaid"
    val assets = file("src/main/assets")
    val core = file("../core-rs")
    val runtime = configurations.named("releaseRuntimeClasspath")
    doLast {
        val data = groovy.json.JsonSlurper().parse(assets.resolve("notices.json")) as Map<*, *>
        val entries = (data["entries"] as List<*>).map { it as Map<*, *> }
        val texts = data["texts"] as Map<*, *>
        check(entries.all { !(texts[it["text"]] as? String).isNullOrBlank() })
        check(entries.distinctBy { it["source"] }.size == entries.size) { "Duplicate notice sources" }
        fun verify(group: String, expected: Set<String>) {
            val listed = entries.filter { it["group"] == group }.map { "${it["name"]}:${it["version"]}" }.toSet()
            check(expected == listed) {
                "$group notices missing ${expected - listed}, obsolete ${listed - expected}"
            }
        }
        verify("Android", runtime.get().resolvedConfiguration.resolvedArtifacts.map {
            it.moduleVersion.id.toString()
        }.toSet())
        val crates = mutableSetOf<String>()
        for (target in listOf("aarch64-linux-android", "x86_64-linux-android")) {
            val process = ProcessBuilder("${System.getenv("HOME")}/.cargo/bin/cargo", "tree",
                "--offline", "--locked", "--target", target, "--edges", "normal", "--prefix", "none",
                "--no-dedupe", "--format", "{p}").directory(core).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            process.inputStream.bufferedReader().useLines { lines ->
                lines.drop(1).forEach { crates.add(it.substringBefore(" (").replace(" v", ":")) }
            }
            check(process.waitFor() == 0) { "Could not resolve Cargo dependencies for $target" }
        }
        verify("Rust", crates)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(assets.resolve("markdown/mermaid.min.js").readBytes())
        check(digest.joinToString("") { "%02x".format(it) } == data["mermaidSha256"]) {
            "Mermaid changed. Review the bundled library and dependency notices."
        }
    }
}
