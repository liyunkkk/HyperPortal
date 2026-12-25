// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock

import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import com.github.leaf.hyperportal.system.PortalFileMetadata
import com.github.leaf.hyperportal.system.PortalSystemUiModule
import com.github.leaf.hyperportal.util.PortalLog
import java.io.FileNotFoundException

private const val AUTHORITY = "com.android.systemui.fileprovider"
private const val PATH = "hyperportal_transfer_dock"

internal fun dockItemUri(item: TransferDockItem): Uri? {
    if (item.filePath != null) {
        return Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(PATH).appendPath(item.id).build()
    }
    return item.uriString?.takeIf { it.startsWith(PortalSystemUiModule.INCOMING_URI_PREFIX) }?.let(Uri::parse)
}

internal object TransferDockFiles {
    @JvmStatic
    fun uriFor(item: TransferDockItem): Uri? = dockItemUri(item)

    @JvmStatic
    fun handles(uri: Uri?): Boolean =
        uri?.authority == AUTHORITY && uri.pathSegments.size == 2 && uri.pathSegments.first() == PATH

    @JvmStatic
    @Throws(FileNotFoundException::class)
    fun open(context: Context, uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Transfer dock files are read-only")
        val (_, file) = TransferDockManager.getInstance(context).storedItem(uri.lastPathSegment.orEmpty())
            ?: throw FileNotFoundException("Transfer dock file unavailable")
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        PortalLog.d("TransferDockFiles", "open uid=${Binder.getCallingUid()} size=${file.length()}")
        return descriptor
    }

    @JvmStatic
    fun query(context: Context, uri: Uri, projection: Array<String>?): MatrixCursor {
        val stored = TransferDockManager.getInstance(context).storedItem(uri.lastPathSegment.orEmpty())
        val metadata = PortalFileMetadata.forQuery(uri.toString(), stored?.first?.title.orEmpty(),
            stored?.second?.length() ?: 0L, projection)
        val cursor = MatrixCursor(metadata.columns, 1)
        if (stored != null) cursor.addRow(metadata.values)
        PortalLog.d("TransferDockFiles", "query uid=${Binder.getCallingUid()} " +
            "projection=${projection?.contentToString()} columns=${metadata.columns.contentToString()}")
        return cursor
    }

    @JvmStatic
    fun mimeType(context: Context, uri: Uri): String? =
        TransferDockManager.getInstance(context).storedItem(uri.lastPathSegment.orEmpty())?.first?.mimeType
}
