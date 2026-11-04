package com.leitorpdf.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Rect
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// aqui é o modo rolar: páginas uma embaixo da outra, com zoom
class ScrollPagesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    var onPageChanged: ((Int) -> Unit)? = null
    var onToggleUi: (() -> Unit)? = null

    var invert: Boolean = false
        set(value) {
            field = value
            adapter.notifyDataSetChanged()
        }

    private var src: PdfSource? = null
    private var count = 0
    private var ratios = FloatArray(0)
    private var generation = 0
    private var zoom = 1f
    private var current = 0
    private val inFlight = HashSet<Int>()

    private val cache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    private val hs = HorizontalScrollView(context)
    private val rv = RecyclerView(context)
    private val lm = LinearLayoutManager(context)
    private val adapter = PageAdapter()

    init {
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = OVER_SCROLL_NEVER
        rv.layoutManager = lm
        rv.adapter = adapter
        rv.setItemViewCacheSize(2)
        rv.itemAnimator = null
        val gap = (8 * resources.displayMetrics.density).toInt()
        rv.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                outRect.bottom = gap
            }
        })
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updateCurrent()
            }
        })
        hs.addView(rv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(hs, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    // aqui define o PDF
    fun setSource(s: PdfSource?) {
        generation++
        src = s
        count = s?.pageCount ?: 0
        ratios = FloatArray(count) { DEFAULT_RATIO }
        cache.evictAll()
        inFlight.clear()
        current = 0
        adapter.notifyDataSetChanged()
    }

    // aqui vai para uma página
    fun scrollToPage(p: Int) {
        if (count == 0) return
        current = p.coerceIn(0, count - 1)
        lm.scrollToPositionWithOffset(current, 0)
    }

    // aqui dá zoom pelos botões
    fun zoomBy(factor: Float) = applyZoom(zoom * factor, width / 2f)

    private fun contentWidth(): Int = (width * zoom).roundToInt().coerceAtLeast(1)

    private fun itemHeight(pos: Int): Int =
        (contentWidth() * (ratios.getOrNull(pos) ?: DEFAULT_RATIO)).roundToInt().coerceAtLeast(1)

    // aqui aplica o zoom
    private fun applyZoom(target: Float, focusX: Float) {
        val newZoom = target.coerceIn(1f, MAX_ZOOM)
        val old = zoom
        if (abs(newZoom - old) < 0.001f || width == 0 || count == 0) return

        val first = lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        val v = lm.findViewByPosition(first)
        val frac = if (v != null && v.height > 0) -v.top.toFloat() / v.height else 0f
        val newScrollX = ((hs.scrollX + focusX) * (newZoom / old) - focusX).roundToInt().coerceAtLeast(0)

        zoom = newZoom
        val lp = rv.layoutParams
        lp.width = if (newZoom <= 1.001f) ViewGroup.LayoutParams.MATCH_PARENT else contentWidth()
        rv.layoutParams = lp
        adapter.notifyDataSetChanged()
        lm.scrollToPositionWithOffset(first, -(frac * itemHeight(first)).roundToInt())

        val vto = hs.viewTreeObserver
        vto.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (hs.viewTreeObserver.isAlive) hs.viewTreeObserver.removeOnGlobalLayoutListener(this)
                hs.scrollTo(newScrollX, 0)
            }
        })
    }

    // aqui descobre qual página está na tela
    private fun updateCurrent() {
        if (count == 0) return
        var p = lm.findFirstVisibleItemPosition()
        if (p < 0) return
        val v = lm.findViewByPosition(p)
        if (v != null && v.bottom < height * 0.35f && p + 1 < count) p++
        if (p != current) {
            current = p
            onPageChanged?.invoke(p)
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                applyZoom(zoom * detector.scaleFactor, detector.focusX)
                return true
            }
        },
    )

    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onToggleUi?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                applyZoom(if (zoom > 1.05f) 1f else 2.5f, e.x)
                return true
            }
        },
    )

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        taps.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = ev.pointerCount > 1

    override fun onTouchEvent(event: MotionEvent): Boolean = true

    private fun renderWidth(): Int = min(width * 3 / 2, 1400).coerceAtLeast(600)

    // aqui desenha a página em segundo plano
    private fun request(pos: Int, iv: ImageView) {
        val s = src ?: return
        if (!inFlight.add(pos)) return
        val gen = generation
        val w = renderWidth()
        Bg.io.execute {
            if (iv.tag != pos || gen != generation) {
                Bg.main.post { if (gen == generation) inFlight.remove(pos) }
                return@execute
            }
            val bmp = try {
                s.render(pos, w)
            } catch (e: Exception) {
                null
            }
            Bg.main.post {
                if (gen != generation) return@post
                inFlight.remove(pos)
                if (bmp == null) return@post
                cache.put(pos, bmp)
                val r = bmp.height.toFloat() / bmp.width
                if (pos < ratios.size && abs(r - ratios[pos]) > 0.005f) {
                    ratios[pos] = r
                    adapter.notifyItemChanged(pos)
                } else if (iv.tag == pos) {
                    iv.setImageBitmap(bmp)
                }
            }
        }
    }

    private class PageHolder(val iv: ImageView) : RecyclerView.ViewHolder(iv)

    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun getItemCount(): Int = count

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val iv = ImageView(parent.context)
            iv.scaleType = ImageView.ScaleType.FIT_XY
            iv.setBackgroundColor(Color.WHITE)
            iv.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, 100)
            return PageHolder(iv)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val iv = holder.iv
            iv.tag = position
            val lp = iv.layoutParams
            lp.height = itemHeight(position)
            iv.layoutParams = lp
            if (invert) iv.colorFilter = ColorMatrixColorFilter(INVERT) else iv.clearColorFilter()
            val bmp = cache.get(position)
            if (bmp != null) {
                iv.setImageBitmap(bmp)
            } else {
                iv.setImageDrawable(null)
                request(position, iv)
            }
        }
    }

    private companion object {
        const val DEFAULT_RATIO = 1.414f
        const val MAX_ZOOM = 3f
        val INVERT = android.graphics.ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
}
