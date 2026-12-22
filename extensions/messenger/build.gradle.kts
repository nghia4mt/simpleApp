dependencies {
    compileOnly(project(":extensions:shared:library"))
    compileOnly(libs.annotation)
    compileOnly(libs.kotlin.stdlib)
    testImplementation(project(":extensions:shared:library"))
    testImplementation(libs.kotlin.stdlib)
    testImplementation("junit:junit:4.13.2")
}

extension {
    name = "extensions/messenger.mpe"
}

android {
    namespace = "app.morphe.extension.messenger"

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        checkOnly += "NewApi"
        error += "NewApi"
        checkOnly += "ObsoleteSdkInt"
        error += "ObsoleteSdkInt"
        abortOnError = true
    }
}
