package com.leitorpdf.mobile

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.util.LruCache
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.leitorpdf.mobile.databinding.ActivityMainBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

// aqui é a tela de leitura
class MainActivity : AppCompatActivity(), TtsController.Listener {

    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var tts: TtsController

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var src: PdfSource? = null
    private var uriKey = ""
    private var page = 0
    private var renderToken = 0
    private var textToken = 0
    private val cache = LruCache<Int, Bitmap>(3)
    private var uiVisible = true

    private var readingText: PageText? = null
    private var readingPage = -1
    private var textShownPage = -1
    private val wordSpan = BackgroundColorSpan(0x99FF8C00.toInt())
    private val sentenceSpan = BackgroundColorSpan(0x55FFDC00)

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        AppCompatDelegate.setDefaultNightMode(
            if (prefs.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO,
        )
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        tts = TtsController(this, this)
        setupViews()
        applyTheme()
        applyTextMode()

        val uriStr = intent?.getStringExtra(EXTRA_URI)
        if (uriStr == null) {
            finish()
            return
        }
        openUri(Uri.parse(uriStr), null)
    }

    override fun onDestroy() {
        super.onDestroy()
        tts.shutdown()
        io.shutdownNow()
        src?.close()
    }

    // aqui liga os botões e gestos
    private fun setupViews() {
        b.pageView.onNext = { userGoTo(page + 1) }
        b.pageView.onPrev = { userGoTo(page - 1) }
        b.pageView.onToggleUi = { setUiVisible(!uiVisible) }
        b.scrollPages.onToggleUi = { setUiVisible(!uiVisible) }
        b.scrollPages.onPageChanged = { p ->
            if (p != page) {
                page = p
                prefs.setLastPage(uriKey, page)
                updatePageLabel()
            }
        }
        b.btnNav.setOnClickListener {
            prefs.scrollMode = !prefs.scrollMode
            applyTextMode()
            toast(
                if (prefs.scrollMode) "Rolagem: role para baixo para passar as páginas"
                else "Toque nas laterais ou deslize para trocar de página",
            )
            if (src != null) showPage(page)
        }

        b.btnOpen.setOnClickListener { finish() }
        b.btnPrev.setOnClickListener { userGoTo(page - 1) }
        b.btnNext.setOnClickListener { userGoTo(page + 1) }
        b.tvPage.setOnClickListener { askPage() }
        b.btnText.setOnClickListener {
            prefs.textMode = !prefs.textMode
            applyTextMode()
            if (prefs.textMode) loadTextForPage(page)
        }
        b.btnSmaller.setOnClickListener { changeSize(-1) }
        b.btnBigger.setOnClickListener { changeSize(1) }
        b.btnTheme.setOnClickListener {
            prefs.dark = !prefs.dark
            AppCompatDelegate.setDefaultNightMode(
                if (prefs.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO,
            )
        }
        b.btnVoice.setOnClickListener { showVoiceDialog() }
        b.btnPlay.setOnClickListener { togglePlay() }
        b.btnStop.setOnClickListener { stopReading() }
        b.btnStop.isEnabled = false

        val textGestures = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    val x = e.x / b.textScroll.width.coerceAtLeast(1)
                    when {
                        x < 0.25f -> userGoTo(page - 1)
                        x > 0.75f -> userGoTo(page + 1)
                        else -> setUiVisible(!uiVisible)
                    }
                    return true
                }

                override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                    if (abs(vx) > 1200f && abs(vx) > abs(vy) * 2f) {
                        if (vx < 0) userGoTo(page + 1) else userGoTo(page - 1)
                        return true
                    }
                    return false
                }
            },
        )
        b.textScroll.setOnTouchListener { _, ev ->
            textGestures.onTouchEvent(ev)
            false
        }
    }

    private fun applyTheme() {
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        b.pageView.invert = night
        b.scrollPages.invert = night
    }

    // aqui troca entre modo imagem, rolar e texto
    private fun applyTextMode() {
        val text = prefs.textMode
        b.textScroll.visibility = if (text) View.VISIBLE else View.GONE
        b.pageView.visibility = if (!text && !prefs.scrollMode) View.VISIBLE else View.GONE
        b.scrollPages.visibility = if (!text && prefs.scrollMode) View.VISIBLE else View.GONE
        b.btnText.text = if (text) "Imagem" else "Texto"
        b.btnNav.text = if (prefs.scrollMode) "Tocar" else "Rolar"
        b.btnSmaller.text = if (text) "A−" else "🔍−"
        b.btnBigger.text = if (text) "A+" else "🔍+"
        b.tvText.setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.fontSp.toFloat())
    }

    // aqui muda zoom (imagem) ou tamanho da letra (texto)
    private fun changeSize(dir: Int) {
        if (prefs.textMode) {
            prefs.fontSp = (prefs.fontSp + dir * 2).coerceIn(12, 56)
            b.tvText.setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.fontSp.toFloat())
            toast("Letra: ${prefs.fontSp} sp")
        } else {
            val f = if (dir > 0) 1.25f else 0.8f
            if (prefs.scrollMode) b.scrollPages.zoomBy(f) else b.pageView.zoomBy(f)
        }
    }

    private fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        val v = if (visible) View.VISIBLE else View.GONE
        b.topBar.visibility = v
        b.bottomBar.visibility = v
        val controller = WindowCompat.getInsetsController(window, b.root)
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun setBusy(on: Boolean) {
        b.progress.visibility = if (on) View.VISIBLE else View.GONE
    }

    // aqui abre o PDF
    private fun openUri(uri: Uri, password: String?, silent: Boolean = false) {
        setBusy(true)
        io.execute {
            try {
                val s = PdfSource.open(applicationContext, uri, password)
                main.post { onOpened(s, uri) }
            } catch (e: PdfException) {
                main.post {
                    setBusy(false)
                    if (!silent || e.kind == PdfException.Kind.PASSWORD_REQUIRED) onOpenError(e, uri)
                }
            } catch (e: Exception) {
                main.post {
                    setBusy(false)
                    if (!silent) showError("Erro inesperado ao abrir o arquivo.\n${e.message ?: ""}")
                }
            }
        }
    }

    private fun onOpenError(e: PdfException, uri: Uri) {
        when (e.kind) {
            PdfException.Kind.PASSWORD_REQUIRED -> askPassword(uri, wrong = false)
            PdfException.Kind.WRONG_PASSWORD -> askPassword(uri, wrong = true)
            else -> showError(e.message ?: "Não foi possível abrir o PDF.")
        }
    }

    private fun showError(message: String) {
        AlertDialog.Builder(this)
            .setTitle("Não foi possível abrir o PDF")
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> if (src == null) finish() }
            .show()
    }

    private fun askPassword(uri: Uri, wrong: Boolean) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Senha"
        }
        AlertDialog.Builder(this)
            .setTitle(if (wrong) "Senha incorreta" else "PDF protegido por senha")
            .setMessage("Digite a senha para abrir o documento.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Abrir") { _, _ -> openUri(uri, input.text.toString()) }
            .setNegativeButton("Cancelar") { _, _ -> if (src == null) finish() }
            .show()
    }

    private fun onOpened(s: PdfSource, uri: Uri) {
        stopReading()
        val old = src
        src = s
        b.scrollPages.setSource(s)
        old?.let { o -> io.execute { o.close() } }
        cache.evictAll()
        uriKey = uri.toString()
        prefs.lastUri = uriKey
        page = prefs.lastPage(uriKey).coerceIn(0, s.pageCount - 1)
        b.emptyHint.visibility = View.GONE
        setBusy(false)
        showPage(page)
        if (page > 0) toast("Retomando da página ${page + 1}")
    }

    private fun targetWidth(): Int = (b.pageView.width.coerceAtLeast(720) * 2).coerceAtMost(2400)

    private fun updatePageLabel() {
        val n = src?.pageCount ?: 0
        b.tvPage.text = if (n > 0) "${page + 1} / $n" else "— / —"
    }

    // aqui vai para outra página (pelo usuário)
    private fun userGoTo(index: Int) {
        val s = src ?: return
        if (index < 0 || index >= s.pageCount) return
        if (tts.state != TtsController.State.IDLE) stopReading()
        showPage(index)
    }

    // aqui mostra a página
    private fun showPage(index: Int) {
        val s = src ?: return
        page = index.coerceIn(0, s.pageCount - 1)
        prefs.setLastPage(uriKey, page)
        updatePageLabel()

        if (prefs.scrollMode) {
            b.scrollPages.scrollToPage(page)
            if (prefs.textMode) loadTextForPage(page)
            return
        }

        val token = ++renderToken
        val cached = cache.get(page)
        if (cached != null) {
            b.pageView.setPage(cached)
            prefetch(page + 1)
        } else {
            setBusy(true)
            val p = page
            io.execute {
                try {
                    val bmp = s.render(p, targetWidth())
                    main.post {
                        if (token == renderToken && src === s) {
                            cache.put(p, bmp)
                            b.pageView.setPage(bmp)
                            setBusy(false)
                            prefetch(p + 1)
                        }
                    }
                } catch (e: Exception) {
                    main.post {
                        if (token == renderToken) {
                            setBusy(false)
                            toast("Falha ao desenhar a página ${p + 1}.")
                        }
                    }
                }
            }
        }
        if (prefs.textMode) loadTextForPage(page)
    }

    // aqui deixa a próxima página pronta
    private fun prefetch(index: Int) {
        val s = src ?: return
        if (index >= s.pageCount || cache.get(index) != null) return
        io.execute {
            try {
                val bmp = s.render(index, targetWidth())
                main.post { if (src === s) cache.put(index, bmp) }
            } catch (_: Exception) {
            }
        }
    }

    // aqui pergunta a página para ir
    private fun askPage() {
        val s = src ?: return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 a ${s.pageCount}"
            setText((page + 1).toString())
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Ir para a página")
            .setView(input)
            .setPositiveButton("Ir") { _, _ ->
                val n = input.text.toString().toIntOrNull()
                if (n != null && n in 1..s.pageCount) userGoTo(n - 1) else toast("Digite um número de 1 a ${s.pageCount}.")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // aqui carrega o texto da página
    private fun loadTextForPage(p: Int) {
        val s = src ?: return
        val token = ++textToken
        io.execute {
            val pt = s.pageText(p)
            main.post {
                if (token == textToken && prefs.textMode && src === s) showText(pt, p)
            }
        }
    }

    private fun showText(pt: PageText, p: Int) {
        textShownPage = p
        val shown = if (pt.isEmpty) "(Esta página não tem texto selecionável — pode ser uma imagem digitalizada.)" else pt.text
        b.tvText.setText(SpannableString(shown), TextView.BufferType.SPANNABLE)
        b.textScroll.scrollTo(0, 0)
    }

    private fun clearHighlight() {
        (b.tvText.text as? Spannable)?.let {
            it.removeSpan(wordSpan)
            it.removeSpan(sentenceSpan)
        }
    }

    // aqui liga/pausa a leitura em voz
    private fun togglePlay() {
        if (src == null) {
            toast("Abra um PDF primeiro.")
            return
        }
        when (tts.state) {
            TtsController.State.SPEAKING -> tts.pause()
            TtsController.State.PAUSED -> tts.resume()
            TtsController.State.IDLE -> {
                if (!tts.ready) toast("Preparando a voz…")
                startReading(page)
            }
        }
    }

    private fun stopReading() {
        tts.stop()
        readingText = null
        clearHighlight()
    }

    // aqui começa a ler a página em voz alta
    private fun startReading(p: Int) {
        val s = src ?: return
        io.execute {
            var idx = p
            var pt = s.pageText(idx)
            while (pt.isEmpty && prefs.autoAdvance && idx + 1 < s.pageCount) {
                idx++
                pt = s.pageText(idx)
            }
            val found = idx
            main.post {
                if (src !== s) return@post
                if (pt.isEmpty) {
                    toast("Nenhum texto nesta página (PDF digitalizado?).")
                    stopReading()
                    return@post
                }
                readingPage = found
                readingText = pt
                if (found != page) showPage(found)
                tts.speak(pt.text, 0)
            }
        }
    }

    // aqui escolhe voz e velocidade
    private fun showVoiceDialog() {
        if (!tts.ready) {
            toast("A voz ainda está carregando. Tente de novo em instantes.")
            return
        }
        val voices = tts.voices()
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }

        val spinner = Spinner(this)
        if (voices.isEmpty()) {
            box.addView(TextView(this).apply { text = "Nenhuma voz encontrada. Instale uma nas configurações de voz do Android." })
        } else {
            box.addView(TextView(this).apply { text = "Voz" })
            spinner.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                voices.map { "${it.name} (${it.locale.displayName})" },
            )
            spinner.setSelection(voices.indexOfFirst { it.name == prefs.voiceName }.coerceAtLeast(0))
            box.addView(spinner)
        }

        val rateLabel = TextView(this).apply { setPadding(0, pad, 0, 0) }
        val seek = SeekBar(this).apply {
            max = 15
            progress = ((prefs.rate - 0.5f) * 10).roundToInt().coerceIn(0, 15)
        }
        fun updateLabel() {
            rateLabel.text = "Velocidade: %.1fx".format(0.5f + seek.progress / 10f)
        }
        updateLabel()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) = updateLabel()
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        box.addView(rateLabel)
        box.addView(seek)

        val auto = CheckBox(this).apply {
            text = "Avançar para a próxima página ao terminar"
            isChecked = prefs.autoAdvance
        }
        box.addView(auto)

        AlertDialog.Builder(this)
            .setTitle("Leitura em voz alta")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                voices.getOrNull(spinner.selectedItemPosition)?.let {
                    if (it.name != prefs.voiceName) {
                        prefs.voiceName = it.name
                        tts.setVoice(it)
                    }
                }
                val r = 0.5f + seek.progress / 10f
                if (r != prefs.rate) {
                    prefs.rate = r
                    tts.setRate(r)
                }
                prefs.autoAdvance = auto.isChecked
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onReady() {
        tts.setRate(prefs.rate)
        prefs.voiceName?.let { name -> tts.voices().firstOrNull { it.name == name }?.let { tts.setVoice(it) } }
    }

    override fun onWord(start: Int, end: Int) {
        if (!prefs.textMode || textShownPage != readingPage) return
        val pt = readingText ?: return
        val sp = b.tvText.text as? Spannable ?: return
        val len = sp.length
        if (start >= len) return
        val (ss, se) = pt.sentenceRange(start)
        sp.setSpan(sentenceSpan, ss.coerceAtMost(len), se.coerceAtMost(len), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(wordSpan, start, end.coerceAtMost(len), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)

        val layout = b.tvText.layout ?: return
        val y = layout.getLineTop(layout.getLineForOffset(start)) + b.tvText.paddingTop
        val top = b.textScroll.scrollY
        val h = b.textScroll.height
        if (y < top + 120 || y > top + h - 220) {
            b.textScroll.smoothScrollTo(0, (y - h / 3).coerceAtLeast(0))
        }
    }

    override fun onFinished() {
        val s = src ?: return
        if (prefs.autoAdvance && readingPage + 1 < s.pageCount) {
            clearHighlight()
            startReading(readingPage + 1)
        } else {
            readingText = null
            clearHighlight()
        }
    }

    override fun onState(state: TtsController.State) {
        b.btnPlay.text = when (state) {
            TtsController.State.SPEAKING -> "⏸ Pausar"
            TtsController.State.PAUSED -> "▶ Continuar"
            TtsController.State.IDLE -> "▶ Ler"
        }
        b.btnStop.isEnabled = state != TtsController.State.IDLE
        b.root.keepScreenOn = state == TtsController.State.SPEAKING
    }

    override fun onTtsError(message: String) {
        toast(message)
    }

    companion object {
        const val EXTRA_URI = "reagme.extra.URI"

        const val EXTRA_NAME = "reagme.extra.NAME"
    }
}
