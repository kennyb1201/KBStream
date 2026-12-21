package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every production file that opens a PosterContextMenu must also expose
 * semantics wiring on its opening element. The definition files themselves
 * are the only exclusions because they declare the menu, not open it.
 */
class MenuSemanticsContractTest {

    @Test
    fun everyMenuSiteFileHasSemanticsWiringOrIsDefinition() {
        val root = sourceRoot()
        val definitionFiles = setOf("PosterContextMenu.kt", "TouchContextMenu.kt")
        val violations = mutableListOf<String>()
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                if (!text.contains("PosterContextMenu(")) return@forEach
                if (file.name in definitionFiles) return@forEach
                if (!text.contains("semanticsActions") && !text.contains("kbCustomActions")) {
                    violations += file.path
                }
            }
        assertTrue(
            "Menu site files without semantics wiring: $violations",
            violations.isEmpty()
        )
    }

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/java"),
            File("app/src/main/java")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Cannot find main source root from ${File(".").absolutePath}")
    }
}
