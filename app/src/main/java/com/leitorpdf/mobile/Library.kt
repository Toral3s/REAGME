package com.leitorpdf.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// aqui é um PDF da biblioteca
data class PdfItem(
    val id: String,
    val name: String,
    val uri: String,
    val size: Long,
    val addedAt: Long,
) {
    val title: String
        get() = if (name.lowercase().endsWith(".pdf")) name.dropLast(4) else name
}

// aqui é um grupo de PDFs
data class PdfGroup(val id: String, val name: String, val pdfIds: Set<String>)

// aqui é a lista de PDFs e grupos (salva em library.json)
class Library private constructor(private val file: File) {

    private val itemList = ArrayList<PdfItem>()
    private val groupList = ArrayList<PdfGroup>()

    init {
        load()
    }

    @Synchronized
    fun items(): List<PdfItem> = itemList.sortedByDescending { it.addedAt }

    // aqui pega os PDFs mais recentes
    @Synchronized
    fun recent(n: Int): List<PdfItem> = itemList.sortedByDescending { it.addedAt }.take(n)

    @Synchronized
    fun itemCount(): Int = itemList.size

    @Synchronized
    fun find(id: String): PdfItem? = itemList.firstOrNull { it.id == id }

    // aqui vê se o PDF já foi adicionado
    @Synchronized
    fun findDuplicate(name: String, size: Long): PdfItem? {
        if (size < 0) return null
        return itemList.firstOrNull { it.size == size && it.name.equals(name, ignoreCase = true) }
    }

    @Synchronized
    fun groups(): List<PdfGroup> = groupList.toList()

    @Synchronized
    fun groupsOf(pdfId: String): Set<String> =
        groupList.filter { pdfId in it.pdfIds }.map { it.id }.toSet()

    @Synchronized
    fun pdfsIn(groupId: String): List<PdfItem> {
        val g = groupList.firstOrNull { it.id == groupId } ?: return emptyList()
        return itemList.filter { it.id in g.pdfIds }.sortedByDescending { it.addedAt }
    }

    @Synchronized
    fun groupNameExists(name: String, exceptId: String?): Boolean =
        groupList.any { it.id != exceptId && it.name.equals(name.trim(), ignoreCase = true) }

    @Synchronized
    fun add(item: PdfItem) {
        itemList.add(item)
        save()
    }

    // aqui tira o PDF da biblioteca (o arquivo continua na pasta)
    @Synchronized
    fun remove(id: String) {
        itemList.removeAll { it.id == id }
        for (i in groupList.indices) {
            val g = groupList[i]
            if (id in g.pdfIds) groupList[i] = g.copy(pdfIds = g.pdfIds - id)
        }
        save()
    }

    @Synchronized
    fun createGroup(name: String): PdfGroup {
        val g = PdfGroup(UUID.randomUUID().toString(), name.trim(), emptySet())
        groupList.add(g)
        save()
        return g
    }

    @Synchronized
    fun renameGroup(id: String, name: String) {
        val i = groupList.indexOfFirst { it.id == id }
        if (i >= 0) {
            groupList[i] = groupList[i].copy(name = name.trim())
            save()
        }
    }

    @Synchronized
    fun deleteGroup(id: String) {
        groupList.removeAll { it.id == id }
        save()
    }

    // aqui define em quais grupos o PDF está
    @Synchronized
    fun setGroupsOf(pdfId: String, groupIds: Set<String>) {
        for (i in groupList.indices) {
            val g = groupList[i]
            val shouldHave = g.id in groupIds
            if (shouldHave != (pdfId in g.pdfIds)) {
                groupList[i] = g.copy(pdfIds = if (shouldHave) g.pdfIds + pdfId else g.pdfIds - pdfId)
            }
        }
        save()
    }

    // aqui define quais PDFs estão no grupo
    @Synchronized
    fun setPdfsOf(groupId: String, pdfIds: Set<String>) {
        val i = groupList.indexOfFirst { it.id == groupId }
        if (i >= 0) {
            groupList[i] = groupList[i].copy(pdfIds = LinkedHashSet(pdfIds))
            save()
        }
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val root = JSONObject(file.readText())
            val items = root.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                itemList.add(
                    PdfItem(
                        o.getString("id"), o.getString("name"), o.getString("uri"),
                        o.optLong("size", -1L), o.optLong("addedAt", 0L),
                    ),
                )
            }
            val groups = root.optJSONArray("groups") ?: JSONArray()
            for (i in 0 until groups.length()) {
                val o = groups.getJSONObject(i)
                val ids = LinkedHashSet<String>()
                val arr = o.optJSONArray("pdfs")
                if (arr != null) for (j in 0 until arr.length()) ids.add(arr.getString(j))
                groupList.add(PdfGroup(o.getString("id"), o.getString("name"), ids))
            }
        } catch (e: Exception) {
            itemList.clear()
            groupList.clear()
        }
    }

    private fun save() {
        try {
            val items = JSONArray()
            for (it in itemList) {
                items.put(
                    JSONObject().put("id", it.id).put("name", it.name).put("uri", it.uri)
                        .put("size", it.size).put("addedAt", it.addedAt),
                )
            }
            val groups = JSONArray()
            for (g in groupList) {
                groups.put(
                    JSONObject().put("id", g.id).put("name", g.name).put("pdfs", JSONArray(g.pdfIds.toList())),
                )
            }
            val root = JSONObject().put("items", items).put("groups", groups)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: Exception) {
        }
    }

    companion object {
        @Volatile
        private var instance: Library? = null

        fun get(context: Context): Library =
            instance ?: synchronized(this) {
                instance ?: Library(File(context.applicationContext.filesDir, "library.json")).also { instance = it }
            }
    }
}
