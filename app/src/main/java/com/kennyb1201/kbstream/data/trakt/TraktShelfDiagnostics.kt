package com.kennyb1201.kbstream.data.trakt

/**
 * Last Library read of Trakt's Collection and Favorites shelves. Counts and a
 * single status word only: no tokens, ids or titles.
 */
object TraktShelfDiagnostics {
    @Volatile
    private var current: String? = null

    fun record(collection: Int, favorites: Int, status: String) {
        current = "trakt.shelves collection=$collection favorites=$favorites read=$status"
    }

    fun line(): String? = current

    fun clear() {
        current = null
    }
}
