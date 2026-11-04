package com.leitorpdf.mobile

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs
import kotlin.math.min

// aqui é a página inteira com zoom (toque nas laterais troca de página)
class PageImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatImageView(context, attrs, defStyleAttr) {

    var onNext: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onToggleUi: (() -> Unit)? = null

    var invert: Boolean = false
        set(value) {
            field = value
            if (value) setColorFilter(ColorMatrixColorFilter(INVERT)) else clearColorFilter()
        }

    private val m = Matrix()
    private val values = FloatArray(9)
    private val rect = RectF()
    private var base = 1f

    init {
        scaleType = ScaleType.MATRIX
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomAt(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        },
    )

    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val x = e.x / width.coerceAtLeast(1)
                when {
                    x < 0.3f -> onPrev?.invoke()
                    x > 0.7f -> onNext?.invoke()
                    else -> onToggleUi?.invoke()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isZoomed()) fit() else zoomAt(2.5f, e.x, e.y)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!scaleDetector.isInProgress && isZoomed()) {
                    m.postTranslate(-dx, -dy)
                    fixTranslation()
                    imageMatrix = m
                }
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (!isZoomed() && abs(vx) > 900f && abs(vx) > abs(vy) * 1.5f) {
                    if (vx < 0) onNext?.invoke() else onPrev?.invoke()
                    return true
                }
                return false
            }
        },
    )

    // aqui troca a página mantendo o zoom
    fun setPage(bitmap: android.graphics.Bitmap) {
        val keep = if (drawable != null && base > 0f) currentScale() / base else 1f
        m.getValues(values)
        val tx = values[Matrix.MTRANS_X]
        setImageBitmap(bitmap)
        fit()
        if (keep > 1.02f && width > 0 && drawable != null) {
            m.getValues(values)
            zoomAt(keep, width / 2f, values[Matrix.MTRANS_Y])
            m.getValues(values)
            m.postTranslate(tx - values[Matrix.MTRANS_X], 0f)
            fixTranslation()
            imageMatrix = m
        }
    }

    // aqui dá zoom pelos botões
    fun zoomBy(factor: Float) = zoomAt(factor, width / 2f, height / 2f)

    private fun isZoomed(): Boolean = currentScale() > base * 1.05f

    private fun currentScale(): Float {
        m.getValues(values)
        return values[Matrix.MSCALE_X]
    }

    // aqui ajusta a página na tela
    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f) return
        base = min(width / dw, height / dh)
        m.reset()
        m.postScale(base, base)
        m.postTranslate((width - dw * base) / 2f, (height - dh * base) / 2f)
        imageMatrix = m
    }

    // aqui dá zoom em um ponto
    private fun zoomAt(factor: Float, fx: Float, fy: Float) {
        if (drawable == null) return
        val cur = currentScale()
        val target = (cur * factor).coerceIn(base, base * 6f)
        val real = target / cur
        m.postScale(real, real, fx, fy)
        fixTranslation()
        imageMatrix = m
    }

    // aqui não deixa a página sair da tela
    private fun fixTranslation() {
        val d = drawable ?: return
        rect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(rect)
        val dx = when {
            rect.width() <= width -> (width - rect.width()) / 2f - rect.left
            rect.left > 0f -> -rect.left
            rect.right < width -> width - rect.right
            else -> 0f
        }
        val dy = when {
            rect.height() <= height -> (height - rect.height()) / 2f - rect.top
            rect.top > 0f -> -rect.top
            rect.bottom < height -> height - rect.bottom
            else -> 0f
        }
        m.postTranslate(dx, dy)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private companion object {
        val INVERT = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
}
