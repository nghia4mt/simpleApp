dependencies {
    compileOnly(libs.annotation)
    compileOnly(libs.protobuf.javalite)
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:shared-youtube:library"))
    compileOnly(project(":extensions:shared-youtube:stub"))
    compileOnly(project(":extensions:youtube:stub"))
    testImplementation(project(":extensions:shared:library"))
    testImplementation(project(":extensions:shared-youtube:library"))
    testImplementation("junit:junit:4.13.2")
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
