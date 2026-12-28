import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Properties
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.zip.ZipFile
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun otaPublicKey(propertyName: String): String =
    localProperties.getProperty(propertyName)?.trim().takeUnless { it.isNullOrBlank() }
        ?: "https://cloud.mail.ru/public/yT4V/JC5C1FwA9"

android {
    namespace = "vad.dashing.tbox"
    compileSdk = 36

    defaultConfig {
        // Separate APK from TBox Monitor — installable side-by-side as HOME.
        applicationId = "ras.dashing.tbox.launcher"
        minSdk = 28
        targetSdk = 36
        versionCode = 139
        versionName = "0.9.63"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
        buildConfigField("String", "TBOX_PROXY_VERSION", "\"${libs.versions.tboxProxy.get()}\"")
        buildConfigField(
            "String",
            "ASSISTANT_LIBS_BUNDLE_ID",
            "\"llama-${libs.versions.llamaAndroid.get()}_sherpa-${libs.versions.sherpaOnnx.get()}_arm64-v8a\"",
        )
        // Set in local.properties (Mail.ru Cloud or Yandex Disk public link):
        //   launcher.update.releasePublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
        //   launcher.update.devPublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
        buildConfigField(
            "String",
            "UPDATE_RELEASE_PUBLIC_KEY",
            "\"${otaPublicKey("launcher.update.releasePublicKey")}\"",
        )
        buildConfigField(
            "String",
            "UPDATE_DEV_PUBLIC_KEY",
            "\"${otaPublicKey("launcher.update.devPublicKey")}\"",
        )
        buildConfigField("String", "UPDATE_SIGNING_CERT_SHA256", "\"\"")
    }
    flavorDimensions += "language"
    productFlavors {
        create("ru") {
            dimension = "language"
            versionNameSuffix = "-ru"
        }
        create("en") {
            dimension = "language"
            versionNameSuffix = "-en"
        }
    }
    buildTypes {
        release {
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
    androidResources {
        ignoreAssetsPattern = "jetour720:models/web:.DS_Store:thumbs.db"
    }
    packaging {
        jniLibs {
            // Assistant native libraries (llama.cpp + sherpa-onnx/ONNX Runtime) are downloaded
            // on demand as assistant_libs_arm64.zip instead of bloating the base APK.
            excludes += listOf(
                "**/libggml*.so",
                "**/libllama.so",
                "**/libjllama.so",
                "**/libmtmd.so",
                "**/libonnxruntime.so",
                "**/libsherpa-onnx-*.so",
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

val validateLauncherCarRigAssets by tasks.registering {
    group = "verification"
    description = "Verifies that launcher GLB and pivot metadata contain required rig nodes."
    val glb = layout.projectDirectory.file("src/main/assets/models/jetour_new.glb")
    val pivots = layout.projectDirectory.file("src/main/assets/models/jetour_car_pivots.json")
    val stampFile = layout.buildDirectory.file("intermediates/validateLauncherCarRigAssets.stamp")
    inputs.files(glb, pivots)
    outputs.file(stampFile)

    doLast {
        val requiredNodes = listOf(
            "p_door01",
            "p_door02",
            "p_door03",
            "p_door04",
            "houbeimen_copy",
        )
        val glbText = glb.asFile.readBytes().toString(Charsets.ISO_8859_1)
        val pivotText = pivots.asFile.readText()
        val missingGlb = requiredNodes.filterNot(glbText::contains)
        val missingPivots = requiredNodes.filterNot(pivotText::contains)
        check(missingGlb.isEmpty() && missingPivots.isEmpty()) {
            "Launcher car rig asset contract broken. " +
                "Missing GLB nodes=$missingGlb, missing pivot references=$missingPivots"
        }
        stampFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText("ok\n")
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(validateLauncherCarRigAssets)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val sherpaOnnxRawAar = configurations.create("sherpaOnnxRawAar") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val patchSherpaOnnxJar by tasks.registering {
    group = "build"
    description = "Extracts sherpa-onnx classes.jar and redirects System.loadLibrary to AssistantNativeLoader."
    val inputAars = sherpaOnnxRawAar.elements
    val outputJar = layout.buildDirectory.file("generated/sherpaOnnxPatched/sherpa-onnx-classes.jar")
    val taskTempDir = temporaryDir
    inputs.files(inputAars)
    outputs.file(outputJar)

    doLast {
        val aarFile = inputAars.get().single().asFile
        val outFile = outputJar.get().asFile
        outFile.parentFile.mkdirs()

        val tempRawJar = File.createTempFile("sherpa-raw-", ".jar", taskTempDir)
        var patchedCalls = 0
        try {
            ZipFile(aarFile).use { zip ->
                val classesEntry = zip.getEntry("classes.jar")
                    ?: error("classes.jar not found in $aarFile")
                zip.getInputStream(classesEntry).use { input ->
                    FileOutputStream(tempRawJar).use { output -> input.copyTo(output) }
                }
            }

            JarFile(tempRawJar).use { inJar ->
                JarOutputStream(FileOutputStream(outFile)).use { outJar ->
                    val entries = inJar.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val newEntry = JarEntry(entry.name)
                        newEntry.time = 0L
                        outJar.putNextEntry(newEntry)
                        val bytes = inJar.getInputStream(entry).use { it.readBytes() }
                        val outBytes = if (entry.name.startsWith("com/k2fsa/sherpa/onnx/") && entry.name.endsWith(".class")) {
                            val reader = ClassReader(bytes)
                            val writer = ClassWriter(reader, 0)
                            val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
                                override fun visitMethod(
                                    access: Int,
                                    name: String?,
                                    descriptor: String?,
                                    signature: String?,
                                    exceptions: Array<out String>?,
                                ): MethodVisitor {
                                    val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                                    return object : MethodVisitor(Opcodes.ASM9, mv) {
                                        override fun visitMethodInsn(
                                            opcode: Int,
                                            owner: String?,
                                            mName: String?,
                                            mDesc: String?,
                                            isInterface: Boolean,
                                        ) {
                                            if (opcode == Opcodes.INVOKESTATIC &&
                                                owner == "java/lang/System" &&
                                                mName == "loadLibrary" &&
                                                mDesc == "(Ljava/lang/String;)V"
                                            ) {
                                                patchedCalls++
                                                super.visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    "vad/dashing/tbox/assistant/AssistantNativeLoader",
                                                    "loadSherpaLibrary",
                                                    "(Ljava/lang/String;)V",
                                                    false,
                                                )
                                            } else {
                                                super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface)
                                            }
                                        }
                                    }
                                }
                            }
                            reader.accept(visitor, 0)
                            writer.toByteArray()
                        } else {
                            bytes
                        }
                        outJar.write(outBytes)
                        outJar.closeEntry()
                    }
                }
            }
            check(patchedCalls > 0) {
                "Expected to redirect System.loadLibrary calls in sherpa-onnx classes.jar, found 0"
            }
            logger.lifecycle("Patched $patchedCalls System.loadLibrary call(s) in sherpa-onnx -> ${outFile.name}")
        } finally {
            tempRawJar.delete()
        }
    }
}

val onnxRuntimeRawAar = configurations.create("onnxRuntimeRawAar") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val patchOnnxRuntimeJar by tasks.registering {
    group = "build"
    description = "Extracts onnxruntime-android classes.jar and redirects System.loadLibrary to AssistantNativeLoader."
    val inputAars = onnxRuntimeRawAar.elements
    val outputJar = layout.buildDirectory.file("generated/onnxRuntimePatched/onnxruntime-classes.jar")
    val taskTempDir = temporaryDir
    inputs.files(inputAars)
    outputs.file(outputJar)

    doLast {
        val aarFile = inputAars.get().single().asFile
        val outFile = outputJar.get().asFile
        outFile.parentFile.mkdirs()

        val tempRawJar = File.createTempFile("ort-raw-", ".jar", taskTempDir)
        var patchedCalls = 0
        try {
            ZipFile(aarFile).use { zip ->
                val classesEntry = zip.getEntry("classes.jar")
                    ?: error("classes.jar not found in $aarFile")
                zip.getInputStream(classesEntry).use { input ->
                    FileOutputStream(tempRawJar).use { output -> input.copyTo(output) }
                }
            }

            JarFile(tempRawJar).use { inJar ->
                JarOutputStream(FileOutputStream(outFile)).use { outJar ->
                    val entries = inJar.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val newEntry = JarEntry(entry.name)
                        newEntry.time = 0L
                        outJar.putNextEntry(newEntry)
                        val bytes = inJar.getInputStream(entry).use { it.readBytes() }
                        val outBytes = if (entry.name == "ai/onnxruntime/OnnxRuntime.class") {
                            val reader = ClassReader(bytes)
                            val writer = ClassWriter(reader, 0)
                            val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
                                override fun visitMethod(
                                    access: Int,
                                    name: String?,
                                    descriptor: String?,
                                    signature: String?,
                                    exceptions: Array<out String>?,
                                ): MethodVisitor {
                                    val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                                    return object : MethodVisitor(Opcodes.ASM9, mv) {
                                        override fun visitMethodInsn(
                                            opcode: Int,
                                            owner: String?,
                                            mName: String?,
                                            mDesc: String?,
                                            isInterface: Boolean,
                                        ) {
                                            if (opcode == Opcodes.INVOKESTATIC &&
                                                owner == "java/lang/System" &&
                                                mName == "loadLibrary" &&
                                                mDesc == "(Ljava/lang/String;)V"
                                            ) {
                                                patchedCalls++
                                                super.visitMethodInsn(
                                                    Opcodes.INVOKESTATIC,
                                                    "vad/dashing/tbox/assistant/AssistantNativeLoader",
                                                    "loadOrtLibrary",
                                                    "(Ljava/lang/String;)V",
                                                    false,
                                                )
                                            } else {
                                                super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface)
                                            }
                                        }
                                    }
                                }
                            }
                            reader.accept(visitor, 0)
                            writer.toByteArray()
                        } else {
                            bytes
                        }
                        outJar.write(outBytes)
                        outJar.closeEntry()
                    }
                }
            }
            check(patchedCalls > 0) {
                "Expected to redirect System.loadLibrary calls in onnxruntime classes.jar, found 0"
            }
            logger.lifecycle("Patched $patchedCalls System.loadLibrary call(s) in onnxruntime -> ${outFile.name}")
        } finally {
            tempRawJar.delete()
        }
    }
}

val patchOnnxRuntimeJni by tasks.registering {
    group = "build"
    description = "Extracts arm64-v8a libonnxruntime4j_jni.so and aligns SHT_GNU_verneed VERS_1.28.0 -> VERS_1.28.2 to match sherpa-onnx."
    val inputAars = onnxRuntimeRawAar.elements
    val outputDir = layout.buildDirectory.dir("generated/onnxRuntimeJniLibs")
    inputs.files(inputAars)
    outputs.dir(outputDir)

    doLast {
        fun elfHash(name: ByteArray): Int {
            var h = 0
            for (b in name) {
                h = (h shl 4) + (b.toInt() and 0xFF)
                val g = h and 0xF0000000.toInt()
                if (g != 0) h = h xor (g ushr 24)
                h = h and g.inv()
            }
            return h
        }

        val aarFile = inputAars.get().single().asFile
        val outSo = outputDir.get().file("arm64-v8a/libonnxruntime4j_jni.so").asFile
        outSo.parentFile.mkdirs()

        val bytes = ZipFile(aarFile).use { zip ->
            val entry = zip.getEntry("jni/arm64-v8a/libonnxruntime4j_jni.so")
                ?: error("jni/arm64-v8a/libonnxruntime4j_jni.so not found in $aarFile")
            zip.getInputStream(entry).use { it.readBytes() }
        }

        // Validate 64-bit little-endian ELF header
        check(
            bytes.size > 64 &&
                bytes[0] == 0x7F.toByte() &&
                bytes[1] == 'E'.code.toByte() &&
                bytes[2] == 'L'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[4] == 2.toByte() && // ELFCLASS64
                bytes[5] == 1.toByte(), // ELFDATA2LSB
        ) { "Unexpected ELF format in libonnxruntime4j_jni.so" }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val eShoff = buf.getLong(40).toInt()
        val eShentsize = buf.getShort(58).toInt() and 0xFFFF
        val eShnum = buf.getShort(60).toInt() and 0xFFFF

        val oldVer = "VERS_1.28.0".toByteArray(Charsets.US_ASCII)
        val newVer = "VERS_1.28.2".toByteArray(Charsets.US_ASCII)
        check(oldVer.size == newVer.size)
        val newHash = elfHash(newVer)

        var patchedEntries = 0
        for (i in 0 until eShnum) {
            val shOff = eShoff + i * eShentsize
            val shType = buf.getInt(shOff + 4)
            if (shType != 0x6ffffffe) continue // SHT_GNU_verneed
            val verneedOffset = buf.getLong(shOff + 24).toInt()
            val verneedSize = buf.getLong(shOff + 32).toInt()
            val strtabIdx = buf.getInt(shOff + 40)
            val strtabShOff = eShoff + strtabIdx * eShentsize
            val strtabOffset = buf.getLong(strtabShOff + 24).toInt()
            val strtabSize = buf.getLong(strtabShOff + 32).toInt()

            var vnPos = verneedOffset
            val vnEnd = verneedOffset + verneedSize
            while (vnPos < vnEnd) {
                val vnCnt = buf.getShort(vnPos + 2).toInt() and 0xFFFF
                val vnAux = buf.getInt(vnPos + 8)
                val vnNext = buf.getInt(vnPos + 12)
                var auxPos = vnPos + vnAux
                repeat(vnCnt) {
                    val vnaHash = buf.getInt(auxPos)
                    val vnaName = buf.getInt(auxPos + 8)
                    val vnaNext = buf.getInt(auxPos + 12)
                    val strPos = strtabOffset + vnaName
                    val strMax = strtabOffset + strtabSize
                    if (strPos + oldVer.size < strMax &&
                        bytes.copyOfRange(strPos, strPos + oldVer.size).contentEquals(oldVer) &&
                        bytes[strPos + oldVer.size] == 0.toByte()
                    ) {
                        check(vnaHash == elfHash(oldVer)) {
                            "Unexpected ELF hash 0x${vnaHash.toString(16)} for VERS_1.28.0"
                        }
                        System.arraycopy(newVer, 0, bytes, strPos, newVer.size)
                        buf.putInt(auxPos, newHash)
                        patchedEntries++
                    }
                    if (vnaNext != 0) auxPos += vnaNext
                }
                if (vnNext == 0) break
                vnPos += vnNext
            }
        }
        check(patchedEntries == 1) {
            "Expected to patch exactly 1 SHT_GNU_verneed entry (VERS_1.28.0 -> VERS_1.28.2), patched $patchedEntries"
        }
        outSo.writeBytes(bytes)
        logger.lifecycle("Patched libonnxruntime4j_jni.so SHT_GNU_verneed: VERS_1.28.0 -> VERS_1.28.2 (hash=0x${newHash.toString(16)})")
    }
}

android.sourceSets.named("main") {
    jniLibs.directories.add(layout.buildDirectory.dir("generated/onnxRuntimeJniLibs").get().asFile.absolutePath)
}

tasks.named("preBuild").configure {
    dependsOn(patchOnnxRuntimeJni)
}

dependencies {
    sherpaOnnxRawAar(libs.sherpa.onnx)
    onnxRuntimeRawAar(libs.onnxruntime.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.datastore.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.material)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.common)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.profileinstaller.profileinstaller)
    implementation(libs.sceneview)
    implementation(libs.llama.android)
    implementation(files(patchSherpaOnnxJar.map { it.outputs.files.singleFile }).builtBy(patchSherpaOnnxJar))
    implementation(files(patchOnnxRuntimeJar.map { it.outputs.files.singleFile }).builtBy(patchOnnxRuntimeJar))
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.androidx.palette)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)
    implementation("com.github.jsparrow2006:tbox-proxy:v${libs.versions.tboxProxy.get()}")
    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
