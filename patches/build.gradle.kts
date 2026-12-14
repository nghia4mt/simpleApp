group = "app.morphe"

patches {
    about {
        name = "simpleApp"
        description = "Personal minimal TikTok patches (anti-tracker & watermark-free downloads)"
        source = "https://github.com/nghia4mt/simpleApp"
        author = "nghia4mt"
        contact = ""
        website = "https://github.com/nghia4mt/simpleApp"
        license = "GNU General Public License v3.0, with additional GPL section 7 requirements"
    }
}

val patchListGeneratorRuntime: Configuration = configurations.create("patchListGeneratorRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    patchListGeneratorRuntime("org.jetbrains.kotlin:kotlin-reflect:2.4.21")

    compileOnly(libs.morphe.patcher)

    // Used by JsonGenerator.
    implementation(libs.gson)

    // Required due to smali, or build fails. Can be removed once smali is bumped.
    implementation(libs.guava)

    // Android API stubs defined here.
    compileOnly(project(":patches:stub"))

    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.morphe.patcher)
}

tasks {
    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"
        dependsOn(jar)

        classpath = sourceSets["main"].runtimeClasspath + patchListGeneratorRuntime
        mainClass.set("app.morphe.util.PatchListGeneratorKt")
        args(project.version.toString())
    }
    publish {
        dependsOn("generatePatchesList")
    }
}
