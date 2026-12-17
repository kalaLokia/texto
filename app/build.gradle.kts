import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "xyz.kalalokia.texto"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "xyz.kalalokia.texto"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    splits {
        abi {
            isEnable = true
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
    description = "Build the native libraries for both Android build types"
}

for (variant in listOf("debug", "release")) {
    val optimized = variant == "release" || providers.gradleProperty("optimizedRust").orNull == "true"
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
