dependencies {
    implementation(project(":extensions:shared-youtube:library"))
    implementation(project(":extensions:shared:library"))
    compileOnly(project(":extensions:shared-youtube:stub"))
}

extension {
    name = "extensions/shared-youtube.mpe"
}

android {
    namespace = "app.morphe.extension.shared.youtube.bundle"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
