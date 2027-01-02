plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.handset.store"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.handset.store"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "2.0.5"

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.incremental", "true")
        }

        // Catalog repository URL and display name.
        val dataBaseUrl = providers.gradleProperty("handset.data.baseUrl")
            .orElse(providers.environmentVariable("HANDSET_DATA_BASE_URL"))
            .orElse("")
            .get()
            .trim()
        val dataBackupBaseUrl = providers.gradleProperty("handset.data.backupBaseUrl")
            .orElse(providers.environmentVariable("HANDSET_DATA_BACKUP_BASE_URL"))
            .orElse("")
            .get()
            .trim()
        val dataLegacyBaseUrl = providers.gradleProperty("handset.data.legacyBaseUrl")
            .orElse(providers.environmentVariable("HANDSET_DATA_LEGACY_BASE_URL"))
            .orElse("")
            .get()
            .trim()
        val catalogName = providers.gradleProperty("handset.catalog.name")
            .orElse("Handset Catalog")
            .get()
        val feedbackEndpoint = providers.gradleProperty("handset.feedback.url")
            .orElse(providers.environmentVariable("HANDSET_FEEDBACK_URL"))
            .orElse("")
            .get()
            .trim()
        val feedbackKey = providers.gradleProperty("handset.feedback.key")
            .orElse(providers.environmentVariable("HANDSET_FEEDBACK_KEY"))
            .orElse("")
            .get()
            .trim()

        // Base URL of the Worker in worker/. Empty keeps accounts and community posts off.
        val apiUrl = providers.gradleProperty("handset.api.url")
            .orElse(providers.environmentVariable("HANDSET_API_URL"))
            .orElse("")
            .get()
            .trim()

        // The signed notices phones check (worker/src/news.js). Without the key they are read from the server.
        val newsRepo = providers.gradleProperty("handset.news.repo").orElse("").get().trim()
        val newsKey = providers.gradleProperty("handset.news.key").orElse("").get().trim()

        fun escaped(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")

        buildConfigField("String", "HANDSET_DATA_BASE_URL", "\"${escaped(dataBaseUrl)}\"")
        buildConfigField("String", "HANDSET_DATA_BACKUP_BASE_URL", "\"${escaped(dataBackupBaseUrl)}\"")
        buildConfigField("String", "HANDSET_DATA_LEGACY_BASE_URL", "\"${escaped(dataLegacyBaseUrl)}\"")
        buildConfigField("String", "HANDSET_CATALOG_NAME", "\"${escaped(catalogName)}\"")
        buildConfigField("String", "HANDSET_FEEDBACK_URL", "\"${escaped(feedbackEndpoint)}\"")
        buildConfigField("String", "HANDSET_API_URL", "\"${escaped(apiUrl)}\"")
        buildConfigField("String", "HANDSET_NEWS_REPO", "\"${escaped(newsRepo)}\"")
        buildConfigField("String", "HANDSET_NEWS_KEY", "\"${escaped(newsKey)}\"")
        buildConfigField("String", "HANDSET_FEEDBACK_KEY", "\"${escaped(feedbackKey)}\"")
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    androidResources {
        // The languages in Settings. Libraries bring their own words in about 80 more.
        localeFilters += listOf("en", "hi", "ar", "es", "fr", "de", "pt", "ru", "tr", "it", "ja", "ko", "zh-rCN", "in", "vi", "pl", "nl", "uk", "bn", "ta", "te")
    }

    dependenciesInfo {
        // Only Google Play can read this list.
        includeInApk = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,INDEX.LIST,DEPENDENCIES}"
            // Used by tools while building, never by the app.
            excludes += listOf("/META-INF/*.version", "/META-INF/maven/**", "/META-INF/proguard/**", "/DebugProbesKt.bin", "/kotlin/**/*.kotlin_builtins", "/**/*.proto")
        }
    }
}

/** Licenses ask for their text to come with the app, so Settings shows these two files. */
abstract class LicenseFiles : DefaultTask() {
    @get:InputFiles
    abstract val texts: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val folder: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun copy() {
        files.sync {
            from(texts)
            into(folder)
        }
    }
}

androidComponents.onVariants { variant ->
    val licenses = tasks.register<LicenseFiles>("${variant.name}LicenseFiles") {
        texts.from(rootProject.file("NOTICE"), rootProject.file("LICENSE"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(licenses, LicenseFiles::folder)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.foundation)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // 5.x races a host's addresses, so one dead address does not stall a download for 15 s.
    implementation(platform(libs.okhttp.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.zxing.core)
    implementation(libs.gplayapi)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(libs.kyant.backdrop)
    implementation(libs.chrisbanes.haze)
    implementation(libs.chrisbanes.haze.blur)

    testImplementation("junit:junit:4.13.2")
}
