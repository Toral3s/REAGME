package com.leitorpdf.mobile

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import java.util.UUID

// aqui é a base das telas Início e Biblioteca (pasta, permissões, adicionar PDFs)
abstract class BaseActivity : AppCompatActivity() {

    protected lateinit var prefs: Prefs
    protected lateinit var library: Library
    protected lateinit var store: StorageManager

    private var pending: (() -> Unit)? = null
    private var waitingSettings = false

    private val pickPdfs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) addPdfs(uris)
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) folderDenied() else onFolderPicked(uri)
    }

    private val requestStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) continuePending() else storagePermissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        AppCompatDelegate.setDefaultNightMode(
            if (prefs.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO,
        )
        super.onCreate(savedInstanceState)
        library = Library.get(this)
        store = StorageManager(this, prefs)
    }

    override fun onResume() {
        super.onResume()
        if (waitingSettings) {
            waitingSettings = false
            pending?.let { ensureStorage(it) }
        }
        onLibraryChanged()
    }

    protected abstract fun showBusy(on: Boolean, message: String = "")

    protected abstract fun onLibraryChanged()

    protected open fun onStorageChanged() {}

    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    protected fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun alive(): Boolean = !isFinishing && !isDestroyed

    // aqui abre o PDF no leitor
    protected fun openReader(item: PdfItem) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_URI, item.uri)
                .putExtra(MainActivity.EXTRA_NAME, item.name),
        )
    }

    // aqui garante que tem pasta e permissão antes de continuar
    protected fun ensureStorage(action: () -> Unit) {
        pending = action
        when {
            !prefs.setupDone -> showStorageSetup(firstRun = true)
            store.usesTree && !store.hasTreeAccess() -> showTreeLost()
            store.needsLegacyPermission() -> requestStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else -> continuePending()
        }
    }

    private fun continuePending() {
        val a = pending
        pending = null
        a?.invoke()
    }

    // aqui abre o seletor de PDFs
    protected fun openPdfPicker() {
        ensureStorage { pickPdfs.launch(arrayOf("application/pdf")) }
    }

    // aqui pergunta onde salvar os PDFs
    protected fun showStorageSetup(firstRun: Boolean) {
        if (!alive()) return
        val b = AlertDialog.Builder(this)
            .setTitle("Onde salvar seus PDFs?")
            .setMessage(
                "Os PDFs que você adicionar serão copiados para a pasta escolhida.\n\n" +
                    "Se preferir, o REAGME usa a pasta padrão Documentos/REAGME.",
            )
            .setPositiveButton("Escolher pasta") { _, _ -> pickFolder.launch(null) }
            .setNegativeButton("Usar Documentos") { _, _ -> chooseDefault() }
        if (firstRun) {
            b.setCancelable(false)
        } else {
            b.setNeutralButton("Cancelar") { _, _ -> pending = null }
        }
        b.show()
    }

    private fun chooseDefault() {
        prefs.storageTree = null
        prefs.setupDone = true
        onStorageChanged()
        ensureStorage(pending ?: {})
    }

    private fun onFolderPicked(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            folderDenied()
            return
        }
        prefs.storageTree = uri.toString()
        prefs.setupDone = true
        onStorageChanged()
        ensureStorage(pending ?: {})
    }

    // aqui é quando o usuário não escolheu a pasta
    private fun folderDenied() {
        if (!alive()) return
        AlertDialog.Builder(this)
            .setTitle("Permissão necessária")
            .setMessage(
                "Para salvar seus PDFs, o REAGME precisa de acesso a uma pasta.\n\n" +
                    "Na tela do Android, escolha a pasta e toque em “Usar esta pasta” e depois em “Permitir”.",
            )
            .setPositiveButton("Tentar novamente") { _, _ -> pickFolder.launch(null) }
            .setNegativeButton("Abrir configurações") { _, _ -> openAppSettings() }
            .setNeutralButton("Usar Documentos") { _, _ -> chooseDefault() }
            .show()
    }

    // aqui é quando perdeu o acesso à pasta
    private fun showTreeLost() {
        if (!alive()) return
        AlertDialog.Builder(this)
            .setTitle("Acesso à pasta perdido")
            .setMessage(
                "O REAGME não tem mais permissão para gravar na pasta escolhida. " +
                    "Ela pode ter sido apagada ou o acesso foi retirado.",
            )
            .setPositiveButton("Escolher pasta novamente") { _, _ -> pickFolder.launch(null) }
            .setNegativeButton("Abrir configurações") { _, _ -> openAppSettings() }
            .setNeutralButton("Usar Documentos") { _, _ -> chooseDefault() }
            .show()
    }

    // aqui é quando a permissão foi negada
    private fun storagePermissionDenied() {
        if (!alive()) return
        val perm = Manifest.permission.WRITE_EXTERNAL_STORAGE
        val canAskAgain = ActivityCompat.shouldShowRequestPermissionRationale(this, perm)
        val b = AlertDialog.Builder(this).setTitle("Permissão necessária")
        if (canAskAgain) {
            b.setMessage("Sem a permissão de armazenamento o REAGME não consegue salvar os PDFs em Documentos. Deseja tentar de novo?")
                .setPositiveButton("Tentar novamente") { _, _ -> requestStorage.launch(perm) }
        } else {
            b.setMessage(
                "A permissão de armazenamento foi negada. Abra as configurações do app, toque em Permissões " +
                    "e permita o acesso a Arquivos e mídia (ou Armazenamento).",
            ).setPositiveButton("Abrir configurações") { _, _ -> openAppSettings() }
        }
        b.setNegativeButton("Escolher pasta") { _, _ -> pickFolder.launch(null) }
            .setNeutralButton("Cancelar") { _, _ -> pending = null }
            .show()
    }

    // aqui abre as configurações do app no Android
    private fun openAppSettings() {
        waitingSettings = true
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
        } catch (e: Exception) {
            waitingSettings = false
            toast("Abra as configurações do Android, procure o REAGME e permita o acesso aos arquivos.")
        }
    }

    // aqui copia os PDFs para a pasta e coloca na biblioteca
    protected fun addPdfs(uris: List<Uri>, openAfter: Boolean = false) {
        if (uris.isEmpty()) return
        ensureStorage { runImport(uris, openAfter) }
    }

    private fun runImport(uris: List<Uri>, openAfter: Boolean) {
        showBusy(true, "Salvando PDFs…")
        val app = applicationContext
        val resolver = app.contentResolver
        Bg.io.execute {
            val added = ArrayList<PdfItem>()
            val existing = ArrayList<PdfItem>()
            val failures = ArrayList<String>()
            var remaining: List<Uri>? = null
            for ((index, uri) in uris.withIndex()) {
                var label = uri.lastPathSegment ?: "arquivo"
                try {
                    val (name, size) = store.describeSource(resolver, uri)
                    label = name
                    val dup = library.findDuplicate(name, size)
                    if (dup != null) {
                        existing.add(dup)
                        continue
                    }
                    val saved = store.save(resolver, uri, name)
                    val item = PdfItem(UUID.randomUUID().toString(), saved.name, saved.uri, saved.size, System.currentTimeMillis())
                    library.add(item)
                    Covers.generate(app, item)
                    added.add(item)
                } catch (e: StorageException) {
                    if (e.kind == StorageException.Kind.PERMISSION) {
                        remaining = uris.subList(index, uris.size)
                        break
                    }
                    failures.add("$label: ${e.message}")
                    if (e.kind == StorageException.Kind.NO_SPACE) break
                } catch (e: Exception) {
                    failures.add("$label: ${e.message ?: "erro inesperado"}")
                }
            }
            Bg.main.post {
                showBusy(false)
                if (!alive()) return@post
                onLibraryChanged()
                val retry = remaining
                if (retry != null) {
                    pending = { runImport(retry, openAfter) }
                    if (store.usesTree) showTreeLost() else storagePermissionDenied()
                    return@post
                }
                if (failures.isNotEmpty()) {
                    AlertDialog.Builder(this)
                        .setTitle("Alguns PDFs não foram salvos")
                        .setMessage(failures.joinToString("\n\n"))
                        .setPositiveButton("OK", null)
                        .show()
                }
                if (added.isNotEmpty()) {
                    toast(if (added.size == 1) "PDF adicionado à biblioteca." else "${added.size} PDFs adicionados à biblioteca.")
                } else if (existing.isNotEmpty() && failures.isEmpty()) {
                    toast(if (existing.size == 1) "Este PDF já estava na biblioteca." else "Esses PDFs já estavam na biblioteca.")
                }
                if (openAfter) (added + existing).firstOrNull()?.let { openReader(it) }
            }
        }
    }

    // aqui é o menu de um PDF
    protected fun showItemMenu(item: PdfItem) {
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(arrayOf("Abrir", "Grupos…", "Remover da biblioteca")) { _, which ->
                when (which) {
                    0 -> openReader(item)
                    1 -> showGroupsFor(item)
                    2 -> confirmRemove(item)
                }
            }
            .show()
    }

    private fun confirmRemove(item: PdfItem) {
        AlertDialog.Builder(this)
            .setTitle("Remover da biblioteca?")
            .setMessage("“${item.title}” deixa de aparecer no REAGME. O arquivo continua salvo na sua pasta.")
            .setPositiveButton("Remover") { _, _ ->
                library.remove(item.id)
                Covers.forget(applicationContext, item.id)
                onLibraryChanged()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // aqui escolhe em quais grupos o PDF fica
    protected fun showGroupsFor(item: PdfItem) {
        val groups = library.groups()
        if (groups.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Você ainda não tem grupos")
                .setMessage("Crie um grupo para organizar seus PDFs.")
                .setPositiveButton("Criar grupo") { _, _ ->
                    promptNewGroup { g ->
                        library.setGroupsOf(item.id, setOf(g.id))
                        onLibraryChanged()
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }
        val names = groups.map { it.name }.toTypedArray()
        val checked = BooleanArray(groups.size) { item.id in groups[it].pdfIds }
        fun saveChecked() {
            val ids = groups.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
            library.setGroupsOf(item.id, ids)
        }
        AlertDialog.Builder(this)
            .setTitle("Grupos de “${item.title}”")
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Salvar") { _, _ ->
                saveChecked()
                onLibraryChanged()
            }
            .setNeutralButton("Novo grupo") { _, _ ->
                saveChecked()
                promptNewGroup { g ->
                    library.setGroupsOf(item.id, library.groupsOf(item.id) + g.id)
                    onLibraryChanged()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // aqui cria um grupo novo
    protected fun promptNewGroup(onCreated: (PdfGroup) -> Unit) {
        val input = EditText(this).apply {
            hint = "Nome do grupo"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Novo grupo")
            .setView(box)
            .setPositiveButton("Criar") { _, _ ->
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() -> toast("Digite um nome para o grupo.")
                    library.groupNameExists(name, null) -> toast("Já existe um grupo com esse nome.")
                    else -> onCreated(library.createGroup(name))
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
