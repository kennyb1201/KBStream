package com.kennyb1201.kbstream.data.reporting

/**
 * The three narrow TorBox lines in COPY DIAGNOSTICS (spec 2026-12-16, §6).
 *
 * Counts, states and HTTP/error codes only. Names, links, hoster tokens, email
 * addresses, account identity fields and API keys never enter this object.
 */
internal object TorBoxDiagnostics {

    @Volatile
    private var account =
        "torbox.account plan=unknown expires_in_days=- cooldown=0 check=unreachable"

    @Volatile
    private var cloud = "torbox.cloud items=0 torrents=0 webdl=0 bytes=0 delete=-"

    @Volatile
    private var webdl = "torbox.webdl add=- hoster_match=-"

    fun account(line: String) {
        account = line.trim()
    }

    fun cloud(items: Int, torrents: Int, webdlCount: Int, bytes: Long, delete: String = "-") {
        cloud = "torbox.cloud items=$items torrents=$torrents webdl=$webdlCount " +
            "bytes=$bytes delete=$delete"
    }

    fun webdl(add: String, hosterMatch: String = "-") {
        webdl = "torbox.webdl add=$add hoster_match=$hosterMatch"
    }

    fun lines(): List<String> = listOf(account, cloud, webdl)

    fun reset() {
        account = "torbox.account plan=unknown expires_in_days=- cooldown=0 check=unreachable"
        cloud = "torbox.cloud items=0 torrents=0 webdl=0 bytes=0 delete=-"
        webdl = "torbox.webdl add=- hoster_match=-"
    }
}
