dependencies {
    compileOnly(libs.annotation)
    compileOnly(libs.protobuf.javalite)
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:shared-youtube:library"))
    compileOnly(project(":extensions:shared-youtube:stub"))
    compileOnly(project(":extensions:youtube:stub"))
}

extension {
    name = "extensions/youtube.mpe"
}

android {
    namespace = "app.morphe.extension.youtube"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
