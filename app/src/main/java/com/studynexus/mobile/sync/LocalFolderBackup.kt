package com.studynexus.mobile.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object LocalFolderBackup {
    private val stampFmt = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    suspend fun writeBackupToFolder(
        context: Context,
        treeUri: Uri,
        backupJson: String,
    ): String = withContext(Dispatchers.IO) {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val fileName = "sn-backup-${stampFmt.format(Instant.now())}-android.json"
        val createdUri = DocumentsContract.createDocument(
            context.contentResolver,
            parentDocUri,
            "application/json",
            fileName,
        ) ?: error("Could not create backup file in selected folder.")
        context.contentResolver.openOutputStream(createdUri)?.use { os ->
            os.write(backupJson.toByteArray(Charsets.UTF_8))
        } ?: error("Could not open output stream for $fileName.")
        fileName
    }
}
