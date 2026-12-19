import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Podpisový klíč: z proměnných prostředí (GitHub Actions) nebo z keystore.properties; jinak debug klíč.
val keyProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? = System.getenv(env) ?: keyProps.getProperty(prop)

android {
    namespace = "cz.hodinky.odjezdy"
    compileSdk = 35

    defaultConfig {
        applicationId = "cz.hodinky.odjezdy"
        minSdk = 30
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "4").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.4"
        // Repozitář na GitHubu, ze kterého si aplikace stahuje aktualizace (prázdné = vypnuto).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("UPDATE_REPO") ?: keyProps.getProperty("updateRepo") ?: ""}\"")
    }

    signingConfigs {
        val storePath = signingValue("SIGNING_STORE_FILE", "storeFile")
        if (storePath != null) {
            create("shared") {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("SIGNING_STORE_PASSWORD", "storePassword")
                keyAlias = signingValue("SIGNING_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("SIGNING_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        val shared = signingConfigs.findByName("shared")
        debug {
            if (shared != null) signingConfig = shared
        }
        release {
            isMinifyEnabled = false
            signingConfig = shared ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    // QR kód pro sdílení hlídaného spoje.
    implementation("com.google.zxing:core:3.5.3")

    // Jednotkové testy logiky hlídání (běží v CI při každém sestavení).
    testImplementation("junit:junit:4.13.2")
    // Skutečné implementace org.json a XmlPull místo prázdných Android stubů.
    testImplementation("org.json:json:20240303")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
