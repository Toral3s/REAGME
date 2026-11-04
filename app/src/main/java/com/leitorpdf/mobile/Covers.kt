package com.leitorpdf.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

// aqui são as threads de fundo
object Bg {
    val io: ExecutorService = Executors.newFixedThreadPool(3)
    val main = Handler(Looper.getMainLooper())
}

// aqui são as capas (primeira página de cada PDF)
object Covers {
    private const val COVER_WIDTH = 360

    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun dir(ctx: Context): File = File(ctx.cacheDir, "covers").apply { mkdirs() }

    private fun fileFor(ctx: Context, id: String): File = File(dir(ctx), "$id.jpg")

    // aqui pega a capa que já está na memória
    fun cached(id: String): Bitmap? = memory.get(id)

    // aqui carrega a capa (usar fora da thread principal)
    fun load(ctx: Context, item: PdfItem): Bitmap? {
        val hit = memory.get(item.id)
        if (hit != null) return hit
        if (item.id in failed) return null
        val f = fileFor(ctx, item.id)
        if (f.exists()) {
            val bmp = BitmapFactory.decodeFile(f.path)
            if (bmp != null) {
                memory.put(item.id, bmp)
                return bmp
            }
        }
        return generate(ctx, item)
    }

    // aqui desenha a primeira página e guarda no cache
    fun generate(ctx: Context, item: PdfItem): Bitmap? {
        val bmp = renderFirstPage(ctx, Uri.parse(item.uri))
        if (bmp == null) {
            failed.add(item.id)
            return null
        }
        try {
            FileOutputStream(fileFor(ctx, item.id)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } catch (e: Exception) {
        }
        memory.put(item.id, bmp)
        return bmp
    }

    // aqui apaga a capa do cache
    fun forget(ctx: Context, id: String) {
        memory.remove(id)
        failed.remove(id)
        fileFor(ctx, id).delete()
    }

    // aqui desenha a primeira página
    private fun renderFirstPage(ctx: Context, uri: Uri): Bitmap? {
        var pfd: ParcelFileDescriptor? = null
        try {
            pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
            return renderFrom(pfd)
        } catch (e: SecurityException) {
            return null
        } catch (e: Exception) {
        } finally {
            try {
                pfd?.close()
            } catch (e: Exception) {
            }
        }
        return renderViaTempCopy(ctx, uri)
    }

    private fun renderViaTempCopy(ctx: Context, uri: Uri): Bitmap? {
        val tmp = File(ctx.cacheDir, "cover_tmp_${System.nanoTime()}.pdf")
        return try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                renderFrom(pfd)
            } finally {
                try {
                    pfd.close()
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    private fun renderFrom(pfd: ParcelFileDescriptor): Bitmap? {
        val renderer = PdfRenderer(pfd)
        try {
            if (renderer.pageCount == 0) return null
            val page = renderer.openPage(0)
            try {
                val w = COVER_WIDTH
                val h = (page.height * (w.toFloat() / page.width)).roundToInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bmp
            } finally {
                page.close()
            }
        } finally {
            renderer.close()
        }
    }
}
