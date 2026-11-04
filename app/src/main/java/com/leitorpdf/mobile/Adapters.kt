package com.leitorpdf.mobile

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.leitorpdf.mobile.databinding.ItemPdfBinding
import com.leitorpdf.mobile.databinding.ItemSectionBinding

// aqui é a lista de capas dos PDFs
class PdfCardAdapter(
    private val onClick: (PdfItem) -> Unit,
    private val onLongClick: (PdfItem) -> Unit,
) : RecyclerView.Adapter<PdfCardAdapter.VH>() {

    private var items: List<PdfItem> = emptyList()

    fun submit(list: List<PdfItem>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(val b: ItemPdfBinding) : RecyclerView.ViewHolder(b.root) {
        var boundId: String? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemPdfBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val item = items[position]
        h.boundId = item.id
        h.b.title.text = item.title
        h.b.root.setOnClickListener { onClick(item) }
        h.b.root.setOnLongClickListener {
            onLongClick(item)
            true
        }

        val cached = Covers.cached(item.id)
        if (cached != null) {
            h.b.cover.setImageBitmap(cached)
            h.b.coverLabel.visibility = View.GONE
            return
        }
        h.b.cover.setImageDrawable(null)
        h.b.coverLabel.visibility = View.VISIBLE
        val app = h.itemView.context.applicationContext
        Bg.io.execute {
            val bmp = Covers.load(app, item)
            if (bmp != null) {
                Bg.main.post {
                    if (h.boundId == item.id) {
                        h.b.cover.setImageBitmap(bmp)
                        h.b.coverLabel.visibility = View.GONE
                    }
                }
            }
        }
    }

    override fun getItemCount(): Int = items.size
}

// aqui é uma seção da biblioteca (Todos ou um grupo)
data class Section(val id: String?, val title: String, val items: List<PdfItem>)

// aqui é a lista de seções, cada uma com uma fileira de capas
class SectionAdapter(
    private val onOpen: (PdfItem) -> Unit,
    private val onLongClick: (PdfItem) -> Unit,
    private val onGroupMenu: (Section) -> Unit,
) : RecyclerView.Adapter<SectionAdapter.VH>() {

    private var sections: List<Section> = emptyList()
    private val pool = RecyclerView.RecycledViewPool()

    fun submit(list: List<Section>) {
        sections = list
        notifyDataSetChanged()
    }

    class VH(val b: ItemSectionBinding, val inner: PdfCardAdapter) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemSectionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val inner = PdfCardAdapter(onOpen, onLongClick)
        b.row.layoutManager = LinearLayoutManager(parent.context, LinearLayoutManager.HORIZONTAL, false)
        b.row.setRecycledViewPool(pool)
        b.row.adapter = inner
        return VH(b, inner)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val s = sections[position]
        h.b.title.text = s.title
        h.b.count.text = s.items.size.toString()
        h.b.btnMenu.visibility = if (s.id != null) View.VISIBLE else View.GONE
        h.b.btnMenu.setOnClickListener { onGroupMenu(s) }
        h.inner.submit(s.items)
        val empty = s.items.isEmpty()
        h.b.row.visibility = if (empty) View.GONE else View.VISIBLE
        h.b.emptyRow.visibility = if (empty) View.VISIBLE else View.GONE
        h.b.emptyRow.text = if (s.id == null) {
            "Nenhum PDF ainda. Toque em “+ PDF” para adicionar."
        } else {
            "Grupo vazio. Toque em ⋯ para adicionar PDFs."
        }
    }

    override fun getItemCount(): Int = sections.size
}
