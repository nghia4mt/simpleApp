import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.EdECPrivateKeySpec
import java.security.spec.NamedParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

object BundleRelease {
    /**
     * MorpheSig1, the bundle signature morphe-patcher 2.1 checks and Morphe Manager 2.3 pins per
     * source: Ed25519 over "MorpheSig1" and the SHA-256 of the archive with an empty comment, stored
     * in the zip comment as "MorpheSig1 <public key> <signature>".
     */
    fun signBundle(bundle: File, privateKey: String?, publicKey: String) {
        val bytes = bundle.readBytes()
        fun length(at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        // The end of central directory record is the last one whose comment reaches the end.
        val end = (bytes.size - 22 downTo maxOf(0, bytes.size - 22 - 0xFFFF)).firstOrNull {
            bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() && bytes[it + 2] == 5.toByte() &&
                bytes[it + 3] == 6.toByte() && length(it + 20) == bytes.size - it - 22
        } ?: throw GradleException("$bundle is not a zip archive")
        val unsigned = bytes.copyOf(end + 22).also { it[end + 20] = 0; it[end + 21] = 0 }
        if (privateKey.isNullOrBlank()) {
            if (unsigned.size != bytes.size) bundle.writeBytes(unsigned)
            return
        }
        val message = "MorpheSig1".toByteArray(Charsets.US_ASCII) + MessageDigest.getInstance("SHA-256").digest(unsigned)
        val keys = KeyFactory.getInstance("Ed25519")
        val signature = Signature.getInstance("Ed25519").run {
            initSign(keys.generatePrivate(EdECPrivateKeySpec(NamedParameterSpec.ED25519, Base64.getDecoder().decode(privateKey.trim()))))
            update(message)
            sign()
        }
        // A raw Ed25519 public key behind its fixed X.509 prefix.
        val x509 = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00) +
            Base64.getDecoder().decode(publicKey)
        val matches = Signature.getInstance("Ed25519").run {
            initVerify(keys.generatePublic(X509EncodedKeySpec(x509)))
            update(message)
            verify(signature)
        }
        if (!matches) throw GradleException("SIMPLEAPP_BUNDLE_SIGNING_KEY is not the key morphe-signing.pub publishes")
        val comment = "MorpheSig1 $publicKey ${Base64.getEncoder().encodeToString(signature)}".toByteArray(Charsets.US_ASCII)
        unsigned[end + 20] = (comment.size and 0xFF).toByte()
        unsigned[end + 21] = (comment.size shr 8).toByte()
        bundle.writeBytes(unsigned + comment)
    }
}

group = "app.morphe"

patches {
    about {
        name = "simpleApp"
        description = "Personal minimal patches for TikTok 48.2.1, Gboard 18.8.3.1022711984-release-arm64-v8a, Facebook 590.1.0.55.111 / 589.0.0.103.55, Messenger 590.0.0.61.199 & YouTube 20.26.46 / 21.23.492 / 21.28.208 / 21.35.448 / 21.46.524 / 21.47.485 / 21.49.128 (anti-tracker, ad-free, downloads, text shortcuts, Messenger privacy, YouTube minimal)"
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
    named("buildAndroid") {
        val bundleFile = layout.buildDirectory.file("libs/patches-${project.version}.mpp")
        val signingKey = providers.environmentVariable("SIMPLEAPP_BUNDLE_SIGNING_KEY")
        val publicKeyFile = rootProject.layout.projectDirectory.file("morphe-signing.pub")
        inputs.property("bundleSigned", signingKey.map { it.isNotBlank() }.orElse(false))
        doLast {
            BundleRelease.signBundle(
                bundleFile.get().asFile,
                signingKey.orNull,
                publicKeyFile.asFile.readText().trim()
            )
        }
    }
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
