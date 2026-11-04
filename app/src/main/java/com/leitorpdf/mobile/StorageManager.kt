package com.leitorpdf.mobile

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

// aqui é o erro ao salvar o PDF
class StorageException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { PERMISSION, NO_SPACE, INVALID, SOURCE, OTHER }
}

// aqui salva os PDFs na pasta escolhida ou em Documentos/REAGME
class StorageManager(private val ctx: Context, private val prefs: Prefs) {

    data class Saved(val uri: String, val name: String, val size: Long)

    val usesTree: Boolean get() = prefs.storageTree != null

    // aqui diz onde os PDFs são salvos
    fun describe(): String {
        val tree = prefs.storageTree ?: return "Documentos/REAGME"
        val name = try {
            DocumentFile.fromTreeUri(ctx, Uri.parse(tree))?.name
        } catch (e: Exception) {
            null
        }
        return name ?: "Pasta escolhida"
    }

    // aqui vê se ainda tem acesso à pasta escolhida
    fun hasTreeAccess(): Boolean {
        val tree = prefs.storageTree ?: return true
        val uri = Uri.parse(tree)
        val granted = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        if (!granted) return false
        return try {
            val doc = DocumentFile.fromTreeUri(ctx, uri)
            doc != null && doc.exists() && doc.canWrite()
        } catch (e: Exception) {
            false
        }
    }

    // aqui vê se precisa pedir permissão (Android 8 e 9)
    fun needsLegacyPermission(): Boolean =
        !usesTree &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED

    // aqui pega nome e tamanho do arquivo
    fun describeSource(resolver: ContentResolver, uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Exception) {
        }
        var n = (name ?: uri.lastPathSegment ?: "documento.pdf").substringAfterLast('/')
        n = n.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        if (n.isEmpty()) n = "documento.pdf"
        if (!n.lowercase().endsWith(".pdf")) n += ".pdf"
        return n to size
    }

    // aqui copia o PDF para o destino
    fun save(resolver: ContentResolver, src: Uri, displayName: String): Saved {
        val raw = try {
            resolver.openInputStream(src)
        } catch (e: Exception) {
            null
        } ?: throw StorageException(StorageException.Kind.SOURCE, "Não foi possível ler “$displayName”.")

        return raw.use { r ->
            val input = BufferedInputStream(r)
            requirePdf(input, displayName)
            try {
                when {
                    prefs.storageTree != null -> saveToTree(resolver, input, displayName)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> saveToMediaStore(resolver, input, displayName)
                    else -> saveLegacy(input, displayName)
                }
            } catch (e: SecurityException) {
                throw StorageException(StorageException.Kind.PERMISSION, "Sem permissão para gravar na pasta de destino.")
            }
        }
    }

    private fun requirePdf(input: BufferedInputStream, name: String) {
        input.mark(2048)
        val buf = ByteArray(1024)
        val n = input.read(buf).coerceAtLeast(0)
        input.reset()
        if (!String(buf, 0, n, Charsets.ISO_8859_1).contains("%PDF-")) {
            throw StorageException(StorageException.Kind.INVALID, "“$name” não parece ser um PDF.")
        }
    }

    private fun baseName(name: String): String = if (name.lowercase().endsWith(".pdf")) name.dropLast(4) else name

    private fun mapIo(e: IOException): StorageException {
        val m = e.message ?: ""
        return if (m.contains("ENOSPC") || m.contains("No space", ignoreCase = true)) {
            StorageException(StorageException.Kind.NO_SPACE, "Sem espaço no armazenamento do celular.")
        } else {
            StorageException(StorageException.Kind.OTHER, "Falha ao gravar o arquivo: $m")
        }
    }

    // aqui salva na pasta escolhida
    private fun saveToTree(resolver: ContentResolver, input: InputStream, name: String): Saved {
        val tree = DocumentFile.fromTreeUri(ctx, Uri.parse(prefs.storageTree))
            ?: throw StorageException(StorageException.Kind.PERMISSION, "A pasta escolhida não está mais acessível.")
        if (!tree.exists() || !tree.canWrite()) {
            throw StorageException(StorageException.Kind.PERMISSION, "Sem permissão de escrita na pasta escolhida.")
        }
        val doc = tree.createFile("application/pdf", baseName(name))
            ?: throw StorageException(StorageException.Kind.OTHER, "Não foi possível criar o arquivo na pasta escolhida.")
        try {
            val out = resolver.openOutputStream(doc.uri)
                ?: throw StorageException(StorageException.Kind.OTHER, "Não foi possível gravar na pasta escolhida.")
            val copied = out.use { input.copyTo(it) }
            return Saved(doc.uri.toString(), doc.name ?: name, copied)
        } catch (e: IOException) {
            doc.delete()
            throw mapIo(e)
        } catch (e: StorageException) {
            doc.delete()
            throw e
        }
    }

    // aqui salva em Documentos/REAGME (Android 10+)
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(resolver: ContentResolver, input: InputStream, name: String): Saved {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/REAGME")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values)
            ?: throw StorageException(StorageException.Kind.OTHER, "Não foi possível criar o arquivo em Documentos/REAGME.")
        try {
            val out = resolver.openOutputStream(uri)
                ?: throw StorageException(StorageException.Kind.OTHER, "Não foi possível gravar em Documentos/REAGME.")
            val copied = out.use { input.copyTo(it) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            var finalName = name
            try {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) finalName = c.getString(0) ?: name
                }
            } catch (e: Exception) {
            }
            return Saved(uri.toString(), finalName, copied)
        } catch (e: IOException) {
            try {
                resolver.delete(uri, null, null)
            } catch (e2: Exception) {
            }
            throw mapIo(e)
        } catch (e: StorageException) {
            try {
                resolver.delete(uri, null, null)
            } catch (e2: Exception) {
            }
            throw e
        }
    }

    // aqui salva em Documentos/REAGME (Android 8 e 9)
    @Suppress("DEPRECATION")
    private fun saveLegacy(input: InputStream, name: String): Saved {
        if (needsLegacyPermission()) {
            throw StorageException(StorageException.Kind.PERMISSION, "Sem permissão de armazenamento.")
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "REAGME")
        if (!dir.exists() && !dir.mkdirs()) {
            throw StorageException(StorageException.Kind.OTHER, "Não foi possível criar a pasta Documentos/REAGME.")
        }
        var target = File(dir, name)
        var n = 1
        while (target.exists()) {
            target = File(dir, "${baseName(name)} ($n).pdf")
            n++
        }
        try {
            val copied = FileOutputStream(target).use { input.copyTo(it) }
            return Saved(Uri.fromFile(target).toString(), target.name, copied)
        } catch (e: IOException) {
            target.delete()
            throw mapIo(e)
        }
    }
}
