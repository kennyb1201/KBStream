package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Batch G4: app-private storage for imported M3U/XMLTV files.
 *
 * Files live under this profile's own directory so a local source never reads
 * another profile's bytes; copying sources between profiles copies the files
 * explicitly, after the source profile's PIN has been verified.
 */
object LocalIptvStore {

    private const val DIR = "iptv_local"

    fun tokenFor(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }.take(24)
    }

    fun store(
        context: Context,
        profileId: String?,
        kind: IptvLocalImportRules.Kind,
        token: String,
        bytes: ByteArray
    ): Boolean = runCatching {
        val dir = profileDir(context, profileId)
        if (!dir.exists() && !dir.mkdirs()) return false
        val target = File(dir, IptvLocalImportRules.fileId(kind, token))
        val temp = File(dir, target.name + ".tmp")
        temp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    fun read(context: Context, profileId: String?, key: String): ByteArray? {
        val kind = IptvLocalImportRules.kindOf(key) ?: return null
        val token = IptvLocalImportRules.tokenOf(key) ?: return null
        return runCatching {
            val file = File(profileDir(context, profileId), IptvLocalImportRules.fileId(kind, token))
            if (file.isFile) file.readBytes() else null
        }.getOrNull()
    }

    /**
     * Copies any local files referenced by [fields] from the source profile's
     * store into the destination profile's store. Runs only after copy-source
     * verification; a destination Guest profile never reaches here.
     */
    fun copyForProfiles(
        context: Context,
        fromProfileId: String?,
        toProfileId: String?,
        fields: IptvSetupRules.Fields
    ) {
        if (fromProfileId == toProfileId) return
        val keys = localKeys(fields)
        keys.forEach { key ->
            val kind = IptvLocalImportRules.kindOf(key) ?: return@forEach
            val token = IptvLocalImportRules.tokenOf(key) ?: return@forEach
            val from = File(profileDir(context, fromProfileId), IptvLocalImportRules.fileId(kind, token))
            val toDir = profileDir(context, toProfileId)
            val to = File(toDir, IptvLocalImportRules.fileId(kind, token))
            if (!from.isFile || to.isFile) return@forEach
            runCatching {
                if (!toDir.exists()) toDir.mkdirs()
                from.copyTo(to, overwrite = false)
            }
        }
    }

    private fun localKeys(fields: IptvSetupRules.Fields): List<String> = buildList {
        listOf(fields.playlistUrl, fields.epgUrl).forEach { url ->
            val trimmed = url.trim()
            if (IptvLocalImportRules.isLocalKey(trimmed)) add(trimmed)
        }
        IptvSetupRules.splitEntries(fields.extraPlaylistUrls).forEach { entry ->
            val url = IptvSetupRules.urlOf(entry)
            if (IptvLocalImportRules.isLocalKey(url)) add(url)
        }
        IptvSetupRules.splitEntries(fields.extraEpgUrls).forEach { entry ->
            val url = IptvSetupRules.urlOf(entry)
            if (IptvLocalImportRules.isLocalKey(url)) add(url)
        }
    }

    private fun profileDir(context: Context, profileId: String?): File {
        val id = (profileId ?: ProfileStorage.activeProfileId(context) ?: "legacy")
            .lowercase(Locale.US)
        return File(File(context.filesDir, DIR), id)
    }
}
