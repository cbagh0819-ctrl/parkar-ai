plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
    id("com.google.android.libraries.mapsplatform.secrets-gradle-plugin")
}

android {
    namespace = "com.parkar.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.parkar.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "3.0.0"

        // Non-secret backend endpoint; AI and Google Routes secrets reside STRICTLY on backend .env
        buildConfigField("String", "PARKAR_API_BASE_URL", "\"http://127.0.0.1:8000\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

secrets {
    propertiesFileName = "secrets.properties"
    defaultPropertiesFileName = "secrets.defaults.properties"
    ignoreList.add("sdk.*")
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.2")

    // Google Maps SDK + Compose + Play Services Location (for Google Maps-style live map + fused tracking)
    implementation("com.google.maps.android:maps-compose:6.4.4")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // ARCore (spatial tracking, camera background in AR mode, 3D arrow rendering)
    implementation("com.google.ar:core:1.57.0")

    // CameraX (live evidence capture & scene photo submission — AI runs strictly on backend)
    val cameraxVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")

    // MapLibre Native SDK (OpenStreetMap-compatible fallback when Google Maps key is absent or offline)
    implementation("org.maplibre.gl:android-sdk:11.8.0")

    // Room offline persistence + WorkManager background sync
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    // Retrofit + OkHttp networking (backend discovery, routes proxy, vision proxy, reports, WebSocket)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
}
