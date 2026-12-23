package com.kennyb1201.kbstream.ui.detail

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * Bounded retention for Detail view models (spec 2026-12-23, G1).
 *
 * Detail used to share the Activity store, so every title visited kept a
 * DetailViewModel (subtitle collectors, episode state, flows) for the life of
 * the process. A small LRU keeps a few recent titles warm while evicting the
 * oldest store, which clears its view models and collectors.
 */
internal object DetailViewModelRetention {
    private const val MAX_RETAINED = 4

    private val owners =
        object : LinkedHashMap<String, ViewModelStoreOwner>(16, 0.75f, true) {}

    @Synchronized
    fun ownerFor(key: String): ViewModelStoreOwner {
        owners[key]?.let { return it }
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore: ViewModelStore = ViewModelStore()
            }
        owners[key] = owner
        while (owners.size > MAX_RETAINED) {
            val eldest = owners.entries.iterator()
            val entry = eldest.next()
            eldest.remove()
            entry.value.viewModelStore.clear()
        }
        return owner
    }
}
