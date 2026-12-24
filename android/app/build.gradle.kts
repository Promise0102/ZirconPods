plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val signingDir = rootProject.file(providers.gradleProperty("zirconSigningDir").getOrElse(".local"))
android {
    namespace = "local.roselink.lite"
    compileSdk = 34
    defaultConfig { applicationId = "local.roselink.lite"; minSdk = 26; targetSdk = 34; versionCode = 18; versionName = "0.15.0-rust.1" }
    buildFeatures { compose = true; buildConfig = true }
    ndkVersion = "28.2.13676358"
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    kotlinOptions { jvmTarget = "1.8" }
    signingConfigs {
        create("local") {
            val password = signingDir.resolve("signing-password.txt")
            val key = signingDir.resolve("local-test.p12")
            if (password.exists() && key.exists()) {
                storeFile = key; storePassword = password.readText().trim()
                keyAlias = "roselink-lite-local"; keyPassword = storePassword
                storeType = "PKCS12"
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingDir.resolve("local-test.p12").exists()) signingConfig = signingConfigs.getByName("local")
        }
    }
    packaging { resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1") }
}

// Build from the checked-in sources on every platform, including Android Studio.
// Only the generated .so files are exposed to AGP. Never package a prebuilt fallback.
val core = rootProject.file("rust")
val rustLibs = layout.buildDirectory.dir("generated/rustJni")
val sdkRoot = androidComponents.sdkComponents.sdkDirectory
val ndkRevision = android.ndkVersion
val buildRust by tasks.registering {
    inputs.files(fileTree(core) { include("Cargo.toml", "Cargo.lock", "src/**/*.rs") })
    inputs.property("ndkRevision", ndkRevision)
    outputs.dir(rustLibs)
    doLast {
        val os = System.getProperty("os.name")
        val windows = os.startsWith("Windows")
        val host = when {
            windows -> "windows-x86_64"
            os.startsWith("Mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val clang = sdkRoot.get().asFile.resolve("ndk/$ndkRevision/toolchains/llvm/prebuilt/$host/bin/")
            .resolve(if (windows) "clang.exe" else "clang")
        check(clang.isFile) { "Install Android NDK $ndkRevision in the Android SDK (missing $clang)" }
        val targets = mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "armv7-linux-androideabi",
            "x86_64" to "x86_64-linux-android",
            "x86" to "i686-linux-android",
        )
        val output = layout.buildDirectory.dir("cargo").get().asFile
        for ((abi, triple) in targets) {
            val target = triple.uppercase().replace('-', '_')
            val clangTarget = triple.replace("armv7-", "armv7a-") + "26"
            project.exec {
                workingDir(core)
                environment("CARGO_TARGET_${target}_LINKER", clang.absolutePath)
                environment("CARGO_TARGET_${target}_RUSTFLAGS",
                    "-C link-arg=--target=$clangTarget -C link-arg=-Wl,-z,max-page-size=16384")
                commandLine("cargo", "build", "--release", "--locked", "--target", triple, "--target-dir", output)
                if (gradle.startParameter.isOffline) args("--offline")
            }
            val dest = rustLibs.get().asFile.resolve(abi)
            dest.mkdirs()
            output.resolve("$triple/release/libzircon_core.so")
                .copyTo(dest.resolve("libzircon_core.so"), overwrite = true)
        }
    }
}
android.sourceSets["main"].jniLibs.srcDir(buildRust)
tasks.named("preBuild") { dependsOn(buildRust) }

dependencies {
    implementation("androidx.window:window:1.3.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-android:0.2.9")
    implementation("androidx.compose.ui:ui:1.7.0")
    implementation("androidx.compose.foundation:foundation:1.7.0")
}
