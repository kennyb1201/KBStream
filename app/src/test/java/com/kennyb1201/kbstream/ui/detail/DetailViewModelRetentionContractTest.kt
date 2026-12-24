package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression for the v0.9.1019 Detail crash:
 * HiltViewModelFactory always creates a SavedStateHandle from CreationExtras,
 * so the retained Detail owner must provide saved-state extras and enable saved
 * state handles before Detail opens its ViewModel.
 */
class DetailViewModelRetentionContractTest {

    @Test
    fun `retained Detail owner provides the saved-state extras Hilt requires`() {
        val source = source("DetailViewModelRetention.kt")
        listOf(
            "SavedStateRegistryOwner",
            "HasDefaultViewModelProviderFactory",
            "SAVED_STATE_REGISTRY_OWNER_KEY",
            "VIEW_MODEL_STORE_OWNER_KEY",
            "savedStateController.performAttach()",
            "savedStateController.performRestore(null)",
            "enableSavedStateHandles()"
        ).forEach { marker ->
            assertTrue("Detail retention must provide: $marker", source.contains(marker))
        }
    }

    @Test
    fun `MainActivity passes the application into the retained owner`() {
        val source = source("MainActivity.kt")
        assertTrue(
            "the retained owner gets the application for its default factory and extras",
            source.contains("DetailViewModelRetention.ownerFor(detailVmKey, application)")
        )
    }

    private fun source(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf(
                "src/main/java/com/kennyb1201/kbstream/ui/detail/$name",
                "app/src/main/java/com/kennyb1201/kbstream/ui/detail/$name"
            ).forEach { relative ->
                val candidate = File(dir, relative)
                if (candidate.isFile) return candidate.readText()
            }
            listOf(
                "src/main/java/com/kennyb1201/kbstream/$name",
                "app/src/main/java/com/kennyb1201/kbstream/$name"
            ).forEach { relative ->
                val candidate = File(dir, relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $name")
    }
}
