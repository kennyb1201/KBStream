package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F15: measured build-weight legs (fonts, ZXing keep, intrinsics, desugar matrix). */
class BuildWeightContractTest {

    private val build = file("app/build.gradle.kts").readText()
    private val proguard = file("app/proguard-rules.pro").readText()
    private val workflow = file(".github/workflows/build.yml").readText()

    @Test
    fun `the bundled Inter statics are subset and documented`() {
        val fonts = File(root(), "app/src/main/res/font")
        val files = listOf("regular", "medium", "semibold", "bold")
            .map { File(fonts, "inter_$it.ttf") }
        files.forEach { assertTrue("missing font: ${it.name}", it.isFile && it.length() > 0) }
        val total = files.sumOf { it.length() }
        assertTrue(
            "the four weights should be well under the 1.67 MB full set, was $total bytes",
            total < 1_000_000L
        )
        assertTrue(file("scripts/subset_inter_fonts.py").isFile)
        val doc = file("docs/inter_font_subset.md").readText()
        assertTrue(doc.contains("U+00A0-024F") && doc.contains("U+2600-26FF"))
        assertTrue(doc.contains("★"))
    }

    @Test
    fun `ZXing keeps only the QR writer and barcode format it uses`() {
        assertFalse(
            "the blanket keep retained every ZXing decoder/encoder",
            proguard.contains("-keep class com.google.zxing.** { *; }")
        )
        assertTrue(proguard.contains("-keep class com.google.zxing.qrcode.QRCodeWriter { *; }"))
        assertTrue(proguard.contains("-keep class com.google.zxing.BarcodeFormat { *; }"))
    }

    @Test
    fun `release Kotlin strips interop assertions and desugar can be matrix-tested`() {
        assertTrue(build.contains("-Xno-param-assertions"))
        assertTrue(build.contains("-Xno-call-assertions"))
        assertTrue(build.contains("-Xno-receiver-assertions"))
        assertTrue(build.contains("name.startsWith(\"compileRelease\")"))
        assertTrue(
            "the desugar matrix defaults to nio until measured",
            build.contains("providers.gradleProperty(\"kbstream.desugar\").orElse(\"nio\")")
        )
        assertTrue(build.contains("\"minimal\" -> coreLibraryDesugaring(libs.desugar.jdk.libs)"))
        assertTrue(workflow.contains("buildweight universal:"))
        assertTrue(workflow.contains("buildweight \$abi:"))
    }

    private fun root(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("project root missing")
    }

    private fun file(path: String): File {
        val candidate = File(root(), path)
        assertTrue("file missing: $path", candidate.isFile)
        return candidate
    }
}
