package org.headfi.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/** Track only read grants acquired by the forum picker. Never record a raw document path. */
internal object ForumUriGrants {
    private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
    internal fun key(uri: String): String =
        MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun record(context: Context, uri: Uri) =
        File(context.noBackupFilesDir, "forum-grants/" + key(uri.toString()))

    /** True only for a new grant. Pre-existing grants are never claimed by this feature. */
    @Synchronized
    fun acquire(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        if (resolver.persistedUriPermissions.any { it.isReadPermission && it.uri == uri }) return false
        val marker = record(context, uri)
        marker.parentFile?.mkdirs()
        if (!marker.exists() && !marker.createNewFile()) return false
        try {
            resolver.takePersistableUriPermission(uri, READ)
        } catch (failure: RuntimeException) {
            marker.delete()
            throw failure
        }
        return true
    }

    /** Call off the main thread. Null means the account has been cleared. */
    @Synchronized
    fun releaseOwned(context: Context, candidates: Set<String>?) {
        if (candidates?.isEmpty() == true) return
        val resolver = context.contentResolver
        val grants = runCatching { resolver.persistedUriPermissions }.getOrNull() ?: return
        for (grant in grants) {
            if (!grant.isReadPermission || candidates != null && grant.uri.toString() !in candidates) continue
            val marker = record(context, grant.uri)
            if (!marker.isFile) continue
            runCatching { resolver.releasePersistableUriPermission(grant.uri, READ) }.onSuccess { marker.delete() }
        }
    }
}
