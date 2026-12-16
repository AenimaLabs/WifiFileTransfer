plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.aenimalabs.wififiletransfer"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.aenimalabs.wififiletransfer"
        minSdk = 16
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {

implementation("androidx.appcompat:appcompat:1.6.1")
    //    implementation(libs.androidx.appcompat)
    //implementation(libs.activity.ktx)
//    implementation(libs.appcompat)
//    implementation(libs.constraintlayout)
//    implementation(libs.material)
//    testImplementation(libs.junit)
//    androidTestImplementation(libs.espresso.core)
//    androidTestImplementation(libs.ext.junit)

}