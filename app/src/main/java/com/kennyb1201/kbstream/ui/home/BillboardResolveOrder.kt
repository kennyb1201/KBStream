package com.kennyb1201.kbstream.ui.home

/**
 * Resolve order follows the pager (spec 2026-12-17, F3.2): start at [priorityKey]
 * when it is in the deal, then walk forward wrapping around. An unknown or null
 * priority keeps the deal order.
 */
internal fun <T> billboardResolveOrder(
    pages: List<T>,
    keyOf: (T) -> String,
    priorityKey: String?
): List<T> {
    if (pages.size <= 1 || priorityKey == null) return pages
    val start = pages.indexOfFirst { keyOf(it) == priorityKey }
    if (start <= 0) return pages
    return pages.drop(start) + pages.take(start)
}

internal fun billboardResolveOrder(
    pages: List<BillboardPage>,
    priorityKey: String?
): List<BillboardPage> = billboardResolveOrder(pages, { it.key }, priorityKey)
