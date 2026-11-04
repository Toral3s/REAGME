package com.leitorpdf.mobile

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import com.leitorpdf.mobile.databinding.ActivityLibraryBinding

// aqui é a biblioteca com todos os PDFs e grupos
class LibraryActivity : BaseActivity() {

    private lateinit var b: ActivityLibraryBinding
    private lateinit var adapter: SectionAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = SectionAdapter(
            onOpen = { openReader(it) },
            onLongClick = { showItemMenu(it) },
            onGroupMenu = { showGroupMenu(it) },
        )
        b.sections.layoutManager = LinearLayoutManager(this)
        b.sections.adapter = adapter

        b.btnBack.setOnClickListener { finish() }
        b.btnAdd.setOnClickListener { openPdfPicker() }
        b.btnNewGroup.setOnClickListener { promptNewGroup { onLibraryChanged() } }
        refresh()
    }

    private fun refresh() {
        val all = library.items()
        val groups = library.groups()
        val sections = ArrayList<Section>()
        sections.add(Section(null, "Todos os PDFs", all))
        for (g in groups) sections.add(Section(g.id, g.name, library.pdfsIn(g.id)))
        adapter.submit(sections)
        b.empty.visibility = if (all.isEmpty() && groups.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onLibraryChanged() = refresh()

    override fun showBusy(on: Boolean, message: String) {
        b.busy.visibility = if (on) View.VISIBLE else View.GONE
        if (on) b.busyText.text = message
    }

    private fun showGroupMenu(section: Section) {
        val id = section.id ?: return
        AlertDialog.Builder(this)
            .setTitle(section.title)
            .setItems(arrayOf("Adicionar ou remover PDFs", "Renomear grupo", "Excluir grupo")) { _, which ->
                when (which) {
                    0 -> pickPdfsForGroup(id)
                    1 -> renameGroup(id)
                    2 -> confirmDeleteGroup(id)
                }
            }
            .show()
    }

    // aqui escolhe quais PDFs ficam no grupo
    private fun pickPdfsForGroup(groupId: String) {
        val group = library.groups().firstOrNull { it.id == groupId } ?: return
        val all = library.items()
        if (all.isEmpty()) {
            toast("Adicione PDFs à biblioteca primeiro.")
            return
        }
        val names = all.map { it.title }.toTypedArray()
        val checked = BooleanArray(all.size) { all[it].id in group.pdfIds }
        AlertDialog.Builder(this)
            .setTitle("PDFs em “${group.name}”")
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Salvar") { _, _ ->
                val ids = all.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
                library.setPdfsOf(groupId, ids)
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renameGroup(groupId: String) {
        val group = library.groups().firstOrNull { it.id == groupId } ?: return
        val input = EditText(this).apply {
            setText(group.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            selectAll()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Renomear grupo")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() -> toast("Digite um nome para o grupo.")
                    library.groupNameExists(name, groupId) -> toast("Já existe um grupo com esse nome.")
                    else -> {
                        library.renameGroup(groupId, name)
                        refresh()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDeleteGroup(groupId: String) {
        val group = library.groups().firstOrNull { it.id == groupId } ?: return
        AlertDialog.Builder(this)
            .setTitle("Excluir grupo?")
            .setMessage("O grupo “${group.name}” será excluído. Os PDFs continuam na biblioteca.")
            .setPositiveButton("Excluir") { _, _ ->
                library.deleteGroup(groupId)
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
