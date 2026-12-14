dependencies {
    compileOnly(libs.annotation)
    testImplementation("junit:junit:4.13.2")
}

extension {
    name = "extensions/gboard.mpe"
}

android {
    namespace = "app.morphe.extension.gboard"

    defaultConfig {
        minSdk = 23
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
