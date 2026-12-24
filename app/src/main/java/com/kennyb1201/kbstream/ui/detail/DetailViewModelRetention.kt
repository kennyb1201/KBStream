package com.kennyb1201.kbstream.ui.detail

import android.app.Application
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

/**
 * Bounded retention for Detail view models (spec 2026-12-23, G1).
 *
 * Detail used to share the Activity store, so every title visited kept a
 * DetailViewModel (subtitle collectors, episode state, flows) for the life of
 * the process. A small LRU keeps a few recent titles warm while evicting the
 * oldest store, which clears its view models and collectors.
 *
 * Each retained owner is a full saved-state-capable owner. Hilt's ViewModel
 * factory always creates a SavedStateHandle from CreationExtras, so the first
 * custom owner that only implemented ViewModelStoreOwner crashed Detail on
 * open (Sentry: missing SAVED_STATE_REGISTRY_OWNER_KEY).
 */
internal object DetailViewModelRetention {
    private const val MAX_RETAINED = 4

    private val owners =
        object : LinkedHashMap<String, RetainedDetailOwner>(16, 0.75f, true) {}

    @Synchronized
    fun ownerFor(key: String, application: Application? = null): ViewModelStoreOwner {
        owners[key]?.let { owner ->
            if (owner.application == null && application != null) owner.attachApp(application)
            return owner
        }
        val owner = RetainedDetailOwner(application)
        owners[key] = owner
        while (owners.size > MAX_RETAINED) {
            val eldest = owners.entries.iterator()
            val entry = eldest.next()
            eldest.remove()
            entry.value.viewModelStore.clear()
        }
        return owner
    }

    private class RetainedDetailOwner(initialApplication: Application?) :
        ViewModelStoreOwner,
        HasDefaultViewModelProviderFactory,
        SavedStateRegistryOwner,
        LifecycleOwner {

        @Volatile var application: Application? = initialApplication
            private set

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)

        override val viewModelStore: ViewModelStore = ViewModelStore()

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        override val defaultViewModelProviderFactory: ViewModelProvider.Factory
            get() = application?.let { ViewModelProvider.AndroidViewModelFactory.getInstance(it) }
                ?: object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T =
                        throw UnsupportedOperationException("Use HiltViewModelFactory")
                }

        override val defaultViewModelCreationExtras: CreationExtras
            get() = MutableCreationExtras().apply {
                set(SAVED_STATE_REGISTRY_OWNER_KEY, this@RetainedDetailOwner)
                set(VIEW_MODEL_STORE_OWNER_KEY, this@RetainedDetailOwner)
                application?.let { set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, it) }
            }

        init {
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            enableSavedStateHandles()
        }

        fun attachApp(app: Application) {
            application = app
        }
    }
}
