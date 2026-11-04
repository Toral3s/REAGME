package com.leitorpdf.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

// aqui é o erro ao abrir o PDF
class PdfException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { INVALID, CORRUPT, UNREADABLE, PASSWORD_REQUIRED, WRONG_PASSWORD }
}

// aqui é o PDF aberto (desenha páginas e lê o texto)
class PdfSource private constructor(
    private val file: File,
    private val renderer: PdfRenderer,
) {
    private val renderLock = Any()
    private val textLock = Any()
    private var textDoc: PDDocument? = null
    private var closed = false

    val pageCount: Int = renderer.pageCount

    // aqui desenha a página
    fun render(index: Int, targetWidth: Int): Bitmap = synchronized(renderLock) {
        check(!closed) { "documento fechado" }
        renderer.openPage(index).use { page ->
            val scale = targetWidth.toFloat() / page.width
            var w = targetWidth
            var h = (page.height * scale).roundToInt()
            val maxPixels = 10_000_000L
            if (w.toLong() * h > maxPixels) {
                val f = sqrt(maxPixels.toDouble() / (w.toLong() * h)).toFloat()
                w = (w * f).toInt().coerceAtLeast(1)
                h = (h * f).toInt().coerceAtLeast(1)
            }
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    // aqui pega o texto da página
    fun pageText(index: Int): PageText {
        synchronized(textLock) {
            if (closed) return PageText.EMPTY
            return try {
                val doc = textDoc ?: PDDocument.load(file).also { textDoc = it }
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                stripper.setStartPage(index + 1)
                stripper.setEndPage(index + 1)
                PageText.from(stripper.getText(doc))
            } catch (e: Throwable) {
                PageText.EMPTY
            }
        }
    }

    fun close() {
        synchronized(renderLock) {
            closed = true
            try { renderer.close() } catch (_: Exception) {}
        }
        synchronized(textLock) {
            try { textDoc?.close() } catch (_: Exception) {}
            textDoc = null
        }
    }

    companion object {
        // aqui abre o PDF (copia para o cache)
        fun open(ctx: Context, uri: Uri, password: String?): PdfSource {
            PDFBoxResourceLoader.init(ctx.applicationContext)
            val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "doc.pdf")

            try {
                val input = ctx.contentResolver.openInputStream(uri)
                    ?: throw PdfException(PdfException.Kind.UNREADABLE, "Não foi possível ler o arquivo.")
                input.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
            } catch (e: PdfException) {
                throw e
            } catch (e: Exception) {
                throw PdfException(PdfException.Kind.UNREADABLE, "Não foi possível ler o arquivo.")
            }

            if (file.length() == 0L) throw PdfException(PdfException.Kind.INVALID, "O arquivo está vazio.")
            val head = file.inputStream().use { s ->
                val buf = ByteArray(1024)
                val n = s.read(buf).coerceAtLeast(0)
                String(buf, 0, n, Charsets.ISO_8859_1)
            }
            if (!head.contains("%PDF-")) {
                throw PdfException(PdfException.Kind.INVALID, "Formato inválido: o arquivo não parece ser um PDF.")
            }

            var useFile = file
            val renderer: PdfRenderer = try {
                openRenderer(useFile)
            } catch (e: SecurityException) {
                if (password == null) {
                    throw PdfException(PdfException.Kind.PASSWORD_REQUIRED, "Este PDF é protegido por senha.")
                }
                useFile = decrypt(file, File(dir, "dec.pdf"), password)
                try {
                    openRenderer(useFile)
                } catch (e2: Exception) {
                    throw PdfException(PdfException.Kind.CORRUPT, "O arquivo está corrompido ou incompleto.")
                }
            } catch (e: Exception) {
                throw PdfException(PdfException.Kind.CORRUPT, "O arquivo está corrompido ou incompleto.")
            }

            if (renderer.pageCount == 0) {
                renderer.close()
                throw PdfException(PdfException.Kind.CORRUPT, "O arquivo não contém páginas legíveis.")
            }
            return PdfSource(useFile, renderer)
        }

        private fun openRenderer(f: File): PdfRenderer =
            PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY))

        private fun decrypt(src: File, dst: File, password: String): File {
            try {
                PDDocument.load(src, password).use { d ->
                    d.setAllSecurityToBeRemoved(true)
                    d.save(dst)
                }
            } catch (e: IOException) {
                if (e.javaClass.simpleName.contains("InvalidPassword")) {
                    throw PdfException(PdfException.Kind.WRONG_PASSWORD, "Senha incorreta.")
                }
                throw PdfException(PdfException.Kind.CORRUPT, "O arquivo está corrompido ou incompleto.")
            }
            return dst
        }
    }
}
