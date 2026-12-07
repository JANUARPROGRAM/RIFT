package com.rift

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Menjaga batas lapisan pada kode sumber (proyek satu modul, jadi kompiler tidak
 * menegakkannya). Aturan dibaca dari baris `import`, sehingga pelanggaran gagal
 * di `./gradlew test` sebelum merembet ke fase berikutnya.
 */
class ArchitectureRulesTest {

    private val root = File("src/main/java/com/rift")

    private fun importsOf(pkg: String): List<Pair<File, String>> =
        File(root, pkg).walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines()
                    .filter { it.trimStart().startsWith("import ") }
                    .map { file to it.trim().removePrefix("import ") }
            }
            .toList()

    private fun assertNoImports(pkg: String, forbidden: List<String>) {
        val violations = importsOf(pkg).filter { (_, imp) -> forbidden.any { imp.startsWith(it) } }
        assertTrue(
            "Lapisan '$pkg' melanggar batas: " +
                violations.joinToString { (f, imp) -> "${f.name} -> $imp" },
            violations.isEmpty(),
        )
    }

    @Test
    fun sumberUtamaDitemukan() {
        // Mencegah tes lolos secara hampa bila direktori kerja salah.
        assertTrue("Direktori sumber tidak ditemukan: ${root.absolutePath}", root.isDirectory)
        assertTrue(File(root, "ui/MainActivity.kt").isFile)
    }

    @Test
    fun protokolDanFramebufferMurniJvm() {
        // Dapat diuji di JVM dan terpisah dari UI/rendering.
        for (pkg in listOf("protocol", "framebuffer")) {
            assertNoImports(
                pkg,
                listOf("android.", "com.rift.ui", "com.rift.renderer", "com.rift.input"),
            )
        }
    }

    @Test
    fun jaringanTidakBergantungUiAtauRenderer() {
        assertNoImports("network", listOf("com.rift.ui", "com.rift.renderer"))
    }

    @Test
    fun rendererTidakMengenalJaringanAtauProtokol() {
        assertNoImports("renderer", listOf("com.rift.network", "com.rift.protocol", "com.rift.ui"))
    }

    @Test
    fun uiTidakMengaksesJaringanAtauProtokolLangsung() {
        assertNoImports("ui", listOf("com.rift.network", "com.rift.protocol"))
    }

    @Test
    fun coreTidakBergantungUi() {
        assertNoImports("core", listOf("com.rift.ui"))
    }
}
