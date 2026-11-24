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

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("src/main/jniLibs")
        }
    }
}

tasks.register("cargoNdkBuild") {
    description = "Compile Rust core for Android ABIs using cargo-ndk"
    val isRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
    inputs.property("isRelease", isRelease)
    inputs.dir(file("../core-rs/src"))
    inputs.file(file("../core-rs/Cargo.toml"))
    outputs.dir(file("src/main/jniLibs"))

    doLast {
        val ndkDir = System.getenv("ANDROID_NDK_HOME")
            ?: System.getenv("NDK_HOME")
            ?: "${android.sdkDirectory.absolutePath}/ndk/${android.ndkVersion}"
        val jniLibsDir = file("src/main/jniLibs")
        jniLibsDir.mkdirs()

        val targets = listOf(
            "arm64-v8a" to "aarch64-linux-android",
            "x86_64" to "x86_64-linux-android"
        )

        val cargoPath = System.getenv("HOME") + "/.cargo/bin"

        for ((abi, _) in targets) {
            val cmd = mutableListOf(
                "$cargoPath/cargo", "ndk",
                "-t", abi,
                "-o", jniLibsDir.absolutePath,
                "build"
            )
            if (isRelease) {
                cmd.add("--release")
            }

            println("Building Rust core for ABI $abi: ${cmd.joinToString(" ")}")
            val process = ProcessBuilder(cmd)
                .directory(file("../core-rs"))
                .apply {
                    val env = environment()
                    env["ANDROID_NDK_HOME"] = ndkDir
                    env["PATH"] = "$cargoPath:${env["PATH"] ?: ""}"
                }
                .inheritIO()
                .start()

            val exitCode = process.waitFor()
            if (exitCode != 0) {
                throw GradleException("cargo-ndk build failed for ABI $abi with exit code $exitCode")
            }
        }
    }
}

tasks.named("preBuild") {
    dependsOn("cargoNdkBuild")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
