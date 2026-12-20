package com.kennyb1201.kbstream.data.settings

import android.content.Context
import java.util.Locale

/**
 * Per-profile Region setting (Batch E). Default US keeps today's watch
 * provider, certification and Catalog Builder behaviour byte-identical.
 * Region is independent of App language: picking Spanish does not move it.
 */
object AppRegion {
    const val DEFAULT = "US"

    data class Option(val code: String, val label: String)

    val OPTIONS: List<Option> = listOf(
        Option("US", "United States"),
        Option("CA", "Canada"),
        Option("GB", "United Kingdom"),
        Option("IE", "Ireland"),
        Option("AU", "Australia"),
        Option("NZ", "New Zealand"),
        Option("DE", "Germany"),
        Option("FR", "France"),
        Option("ES", "Spain"),
        Option("PT", "Portugal"),
        Option("IT", "Italy"),
        Option("NL", "Netherlands"),
        Option("SE", "Sweden"),
        Option("NO", "Norway"),
        Option("DK", "Denmark"),
        Option("FI", "Finland"),
        Option("PL", "Poland"),
        Option("RU", "Russia"),
        Option("MX", "Mexico"),
        Option("BR", "Brazil"),
        Option("AR", "Argentina"),
        Option("CL", "Chile"),
        Option("CO", "Colombia"),
        Option("PE", "Peru"),
        Option("IN", "India"),
        Option("JP", "Japan"),
        Option("KR", "South Korea"),
        Option("CN", "China"),
        Option("TW", "Taiwan"),
        Option("HK", "Hong Kong"),
        Option("SG", "Singapore")
    )

    fun normalize(code: String?): String {
        val clean = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return if (clean.length == 2 && clean.all { it in 'A'..'Z' }) clean else DEFAULT
    }

    fun label(code: String?): String {
        val normalized = normalize(code)
        return OPTIONS.firstOrNull { it.code == normalized }?.label ?: normalized
    }

    fun selected(context: Context): String = normalize(AppPreferences.getAppRegion(context))

    fun pickerOptions(): List<Pair<String, String>> = OPTIONS.map { it.label to it.code }
}
