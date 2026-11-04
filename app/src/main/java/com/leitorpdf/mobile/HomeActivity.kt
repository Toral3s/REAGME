package com.leitorpdf.mobile

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.recyclerview.widget.LinearLayoutManager
import com.leitorpdf.mobile.databinding.ActivityHomeBinding

// aqui é a página inicial
class HomeActivity : BaseActivity() {

    private lateinit var b: ActivityHomeBinding
    private lateinit var adapter: PdfCardAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = PdfCardAdapter(onClick = { openReader(it) }, onLongClick = { showItemMenu(it) })
        b.recent.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        b.recent.adapter = adapter

        b.btnSeeAll.setOnClickListener { startActivity(Intent(this, LibraryActivity::class.java)) }
        b.addArea.setOnClickListener { openPdfPicker() }
        b.btnChangeFolder.setOnClickListener { showStorageSetup(firstRun = false) }
        b.btnTheme.setOnClickListener {
            prefs.dark = !prefs.dark
            AppCompatDelegate.setDefaultNightMode(
                if (prefs.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO,
            )
        }

        refresh()
        handleIntent(intent)
        if (!prefs.setupDone) b.root.post { ensureStorage { } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    // aqui trata o PDF aberto por outro app
    private fun handleIntent(i: Intent?) {
        val it = i ?: return
        val data = it.data ?: return
        if (it.action == Intent.ACTION_VIEW) {
            it.data = null
            addPdfs(listOf(data), openAfter = true)
        }
    }

    private fun refresh() {
        val recent = library.recent(5)
        adapter.submit(recent)
        b.recent.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        b.empty.visibility = if (recent.isEmpty()) View.VISIBLE else View.GONE
        b.folderLabel.text = "Salvando em: ${store.describe()}"
    }

    override fun onLibraryChanged() = refresh()

    override fun onStorageChanged() = refresh()

    override fun showBusy(on: Boolean, message: String) {
        b.busy.visibility = if (on) View.VISIBLE else View.GONE
        if (on) b.busyText.text = message
    }
}
