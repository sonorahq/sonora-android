import org.gradle.process.ExecOperations

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Writes the Fluent files of `i18n/` as string resources, and the resources by their keys. It needs Python 3. */
@CacheableTask
abstract class Translate @Inject constructor(private val run: ExecOperations) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val translations: DirectoryProperty

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scripts: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @get:OutputDirectory
    abstract val kotlin: DirectoryProperty

    @TaskAction
    fun write() {
        val folders = listOf(resources, kotlin).map { it.get().asFile }
        folders.forEach { it.deleteRecursively() }
        val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
        run.exec { commandLine(listOf(python, scripts.first { it.name == "strings.py" }.path) + folders.map { it.path }) }
    }
}

/** The keystore releases are signed with. It comes from the environment and never from the repository. */
val releaseKeystore: String? = System.getenv("SONORA_KEYSTORE")?.takeIf(String::isNotBlank)

android {
    namespace = "org.sonorahq.sonora"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.sonorahq.sonora"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // The core is built for this one alone.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("SONORA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SONORA_KEY_ALIAS")
                keyPassword = System.getenv("SONORA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Without the release key it is signed with the debug one, so it installs over a debug build on the same phone.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Android maps a font that lies in the apk as it is, and copies any other into memory whole.
    androidResources { noCompress += "ttf" }

    // What a language lacks is drawn in English, and a plural form it lacks in the one for any number.
    lint { disable += listOf("MissingTranslation", "MissingQuantity") }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

val translate = tasks.register<Translate>("translate") {
    translations = rootProject.layout.projectDirectory.dir("i18n")
    scripts.from(rootProject.files("tools/strings.py", "tools/fluent.py"))
}

androidComponents.onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(translate, Translate::resources)
    variant.sources.java?.addGeneratedSourceDirectory(translate, Translate::kotlin)
}

dependencies {
    val compose = "1.9.5"

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("androidx.compose.ui:ui:$compose")
    implementation("androidx.compose.foundation:foundation:$compose")
    // It has numbers of its own. The sheets, dialogs and their back gesture are built around what this version does.
    implementation("androidx.compose.material3:material3:1.3.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("dev.chrisbanes.haze:haze:1.5.4")

    implementation("androidx.media3:media3-session:1.5.1")
    // What the generated bindings of the core call it through.
    implementation("net.java.dev.jna:jna:5.15.0@aar")

    testImplementation("junit:junit:4.13.2")
}
