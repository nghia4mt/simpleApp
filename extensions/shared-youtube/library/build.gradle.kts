plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.morphe.extension.shared.youtube"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.gson)
    implementation(libs.protobuf.javalite)
    compileOnly(libs.annotation)
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:shared-youtube:stub"))
}
