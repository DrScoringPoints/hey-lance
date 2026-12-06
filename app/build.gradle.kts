import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun loadKeystoreProps(): Properties? {
    val local = Properties()
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) localFile.inputStream().use { local.load(it) }
    val path = local.getProperty("heyLance.keystoreProps")
        ?: rootProject.file("keystore.properties").absolutePath
    val file = file(path)
    if (!file.exists()) return null
    return Properties().apply { file.inputStream().use { load(it) } }
}

android {
    namespace = "com.heylance.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.heylance.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "2.0.1"
    }

    signingConfigs {
        val props = loadKeystoreProps()
        if (props != null) {
            create("release") {
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.alphacephei:vosk-android:0.3.47")
    testImplementation("junit:junit:4.13.2")
}

val voskModelDir = layout.projectDirectory.dir("src/main/assets/vosk-model-small-en-us")
val voskModelUrl = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

tasks.register("downloadVoskModel") {
    onlyIf { !voskModelDir.file("conf/model.conf").asFile.exists() }
    doLast {
        val dest = voskModelDir.asFile
        dest.parentFile.mkdirs()
        val tmp = layout.buildDirectory.file("vosk-model-small-en-us-0.15.zip").get().asFile
        tmp.parentFile.mkdirs()
        val curl = exec {
            commandLine("curl", "-L", "--fail", "--retry", "3", "-o", tmp.absolutePath, voskModelUrl)
            isIgnoreExitValue = true
        }
        if (curl.exitValue != 0) {
            throw GradleException("Failed to download the Vosk model from $voskModelUrl")
        }
        exec {
            commandLine("unzip", "-o", "-q", tmp.absolutePath, "-d", dest.parentFile.absolutePath)
        }
        val unpacked = File(dest.parentFile, "vosk-model-small-en-us-0.15")
        if (unpacked.exists()) {
            if (dest.exists() && dest.absolutePath != unpacked.absolutePath) {
                dest.deleteRecursively()
            }
            if (dest.absolutePath != unpacked.absolutePath) {
                unpacked.renameTo(dest)
            }
        }
        tmp.delete()
        if (!dest.resolve("conf/model.conf").exists()) {
            throw GradleException("Vosk model download did not unpack conf/model.conf")
        }
    }
}

tasks.named("preBuild").configure { dependsOn("downloadVoskModel") }
