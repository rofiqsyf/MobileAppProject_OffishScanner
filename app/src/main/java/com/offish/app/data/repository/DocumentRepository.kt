package com.offish.app.data.repository

import android.content.Context
import androidx.core.util.AtomicFile
import com.offish.app.domain.model.Document
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.UUID

enum class DocumentSortOrder(val label: String) {
    NEWEST("Terbaru"),
    OLDEST("Terlama"),
    NAME_ASC("Nama A–Z"),
    NAME_DESC("Nama Z–A"),
    SIZE_DESC("Ukuran Terbesar")
}

class DocumentRepository(private val context: Context) {

    private val storageDir = File(context.filesDir, "documents").apply { mkdirs() }
    private val indexFile = File(storageDir, "documents_index.json")
    private val atomicFile = AtomicFile(indexFile)
    private val mutex = Mutex()

    private val _documents = MutableStateFlow<List<Document>>(emptyList())
    val documents: StateFlow<List<Document>> = _documents.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        val jsonStr = try {
            String(atomicFile.readFully(), Charsets.UTF_8)
        } catch (_: FileNotFoundException) {
            _documents.value = emptyList()
            return
        } catch (e: Exception) {
            e.printStackTrace()
            _documents.value = emptyList()
            return
        }

        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<Document>()

            for (i in 0 until jsonArray.length()) {
                try {
                    val obj = jsonArray.getJSONObject(i)
                    val tagsList = mutableListOf<String>()
                    val tagsArr = obj.optJSONArray("tags")
                    if (tagsArr != null) {
                        for (t in 0 until tagsArr.length()) {
                            val tagVal = tagsArr.optString(t).trim()
                            if (tagVal.isNotEmpty()) tagsList.add(tagVal)
                        }
                    }

                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = obj.optString("title").takeIf { it.isNotBlank() } ?: "Dokumen"
                    val pdfPath = obj.optString("pdfPath").takeIf { it.isNotBlank() } ?: continue

                    list.add(
                        Document(
                            id = id,
                            title = title,
                            pdfPath = pdfPath,
                            thumbnailPath = obj.optString("thumbnailPath").takeIf { it.isNotBlank() },
                            pageCount = obj.optInt("pageCount", 1).coerceAtLeast(1),
                            fileSize = obj.optLong("fileSize", 0L).coerceAtLeast(0L),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                            tags = tagsList,
                            folder = obj.optString("folder").takeIf { it.isNotBlank() },
                            ocrContent = obj.optString("ocrContent").takeIf { it.isNotBlank() },
                            isStarred = obj.optBoolean("isStarred", false)
                        )
                    )
                } catch (itemEx: Exception) {
                    itemEx.printStackTrace()
                }
            }
            _documents.value = list.sortedByDescending { it.updatedAt }
        } catch (e: Exception) {
            e.printStackTrace()
            try {
                if (indexFile.exists()) {
                    indexFile.copyTo(File(storageDir, "documents_index_corrupt_${System.currentTimeMillis()}.json"), overwrite = true)
                }
            } catch (_: Exception) { }
            _documents.value = emptyList()
        }
    }

    private suspend fun persistToDiskLocked() = withContext(Dispatchers.IO) {
        val jsonArray = JSONArray()
        for (doc in _documents.value) {
            val obj = JSONObject().apply {
                put("id", doc.id)
                put("title", doc.title)
                put("pdfPath", doc.pdfPath)
                put("thumbnailPath", doc.thumbnailPath ?: "")
                put("pageCount", doc.pageCount)
                put("fileSize", doc.fileSize)
                put("createdAt", doc.createdAt)
                put("updatedAt", doc.updatedAt)
                put("folder", doc.folder ?: "")
                put("ocrContent", doc.ocrContent ?: "")
                put("isStarred", doc.isStarred)

                val tagsArr = JSONArray()
                doc.tags.forEach { tagsArr.put(it) }
                put("tags", tagsArr)
            }
            jsonArray.put(obj)
        }

        var fos: FileOutputStream? = null
        try {
            fos = atomicFile.startWrite()
            fos.write(jsonArray.toString(2).toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(fos)
        } catch (e: Exception) {
            atomicFile.failWrite(fos)
            e.printStackTrace()
        }
    }

    suspend fun saveDocument(document: Document) = mutex.withLock {
        val current = _documents.value.toMutableList()
        val index = current.indexOfFirst { it.id == document.id }
        val isNew = index < 0
        if (index >= 0) {
            current[index] = document
        } else {
            current.add(0, document)
        }
        _documents.value = current.sortedByDescending { it.updatedAt }
        persistToDiskLocked()

        // Automatically mirror newly created documents to public folder Documents/Offish/
        // so users can immediately see them in the phone's File Manager.
        if (isNew) {
            withContext(Dispatchers.IO) {
                try {
                    val srcFile = File(document.pdfPath)
                    if (srcFile.exists() && srcFile.length() > 0L) {
                        FileUtils.saveDocumentToPublicFolder(
                            context = context,
                            sourceFile = srcFile,
                            desiredName = document.title
                        )
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    suspend fun deleteDocument(id: String) = mutex.withLock {
        val remaining = _documents.value.filterNot { it.id == id }
        val doc = _documents.value.find { it.id == id }
        if (doc != null) {
            val remainingPdfPaths = remaining.map { it.pdfPath }.toSet()
            val remainingThumbPaths = remaining.mapNotNull { it.thumbnailPath }.toSet()
            withContext(Dispatchers.IO) {
                try {
                    if (!remainingPdfPaths.contains(doc.pdfPath)) {
                        File(doc.pdfPath).delete()
                    }
                    doc.thumbnailPath?.let { thumb ->
                        if (!remainingThumbPaths.contains(thumb)) {
                            File(thumb).delete()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            _documents.value = remaining
            persistToDiskLocked()
        }
    }

    suspend fun deleteBatch(ids: List<String>) = mutex.withLock {
        val idSet = ids.toSet()
        if (idSet.isEmpty()) return@withLock
        val toDelete = _documents.value.filter { idSet.contains(it.id) }
        val remaining = _documents.value.filterNot { idSet.contains(it.id) }
        val remainingPdfPaths = remaining.map { it.pdfPath }.toSet()
        val remainingThumbPaths = remaining.mapNotNull { it.thumbnailPath }.toSet()

        withContext(Dispatchers.IO) {
            for (doc in toDelete) {
                try {
                    if (!remainingPdfPaths.contains(doc.pdfPath)) {
                        File(doc.pdfPath).delete()
                    }
                    doc.thumbnailPath?.let { thumb ->
                        if (!remainingThumbPaths.contains(thumb)) {
                            File(thumb).delete()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        _documents.value = remaining
        persistToDiskLocked()
    }

    suspend fun toggleStar(id: String) = mutex.withLock {
        val current = _documents.value.map {
            if (it.id == id) it.copy(isStarred = !it.isStarred) else it
        }
        _documents.value = current
        persistToDiskLocked()
    }

    suspend fun renameDocument(id: String, newTitle: String) = mutex.withLock {
        val sanitized = newTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        val finalTitle = if (sanitized.isBlank()) "Dokumen_Tanpa_Nama" else sanitized
        val current = _documents.value.map {
            if (it.id == id) it.copy(title = finalTitle, updatedAt = System.currentTimeMillis()) else it
        }.sortedByDescending { it.updatedAt }
        _documents.value = current
        persistToDiskLocked()
    }

    suspend fun setStarBatch(ids: Set<String>, starred: Boolean) = mutex.withLock {
        val current = _documents.value.map {
            if (ids.contains(it.id)) it.copy(isStarred = starred) else it
        }
        _documents.value = current
        persistToDiskLocked()
    }

    suspend fun updateTags(id: String, newTags: List<String>) = mutex.withLock {
        val cleaned = newTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val current = _documents.value.map { doc ->
            if (doc.id == id) {
                val fallbackTag = if (File(doc.pdfPath).extension.equals("docx", ignoreCase = true)) "Word" else "PDF"
                doc.copy(tags = cleaned.ifEmpty { listOf(fallbackTag) }, updatedAt = System.currentTimeMillis())
            } else doc
        }.sortedByDescending { it.updatedAt }
        _documents.value = current
        persistToDiskLocked()
    }

    suspend fun duplicateDocument(id: String): Document? = mutex.withLock {
        val srcDoc = _documents.value.find { it.id == id } ?: return@withLock null
        val srcFile = File(srcDoc.pdfPath)
        if (!srcFile.exists()) return@withLock null

        val newId = UUID.randomUUID().toString()
        val ext = srcFile.extension.ifBlank { "pdf" }
        val destFile = File(storageDir, "copy_${System.currentTimeMillis()}_${newId.take(6)}.$ext")
        val copiedThumbPath = withContext(Dispatchers.IO) {
            try {
                srcFile.copyTo(destFile, overwrite = true)
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext null to false
            }

            val newThumb = srcDoc.thumbnailPath?.let { origThumb ->
                val thumbFile = File(origThumb)
                if (thumbFile.exists()) {
                    val destThumb = File(storageDir, "thumb_copy_${newId.take(8)}.${thumbFile.extension.ifBlank { "jpg" }}")
                    try {
                        thumbFile.copyTo(destThumb, overwrite = true)
                        destThumb.absolutePath
                    } catch (_: Exception) {
                        null
                    }
                } else null
            }
            newThumb to true
        }

        if (!copiedThumbPath.second) return@withLock null

        val now = System.currentTimeMillis()
        val copyDoc = srcDoc.copy(
            id = newId,
            title = "${srcDoc.title} (Salinan)",
            pdfPath = destFile.absolutePath,
            thumbnailPath = copiedThumbPath.first,
            fileSize = destFile.length(),
            createdAt = now,
            updatedAt = now,
            isStarred = false
        )
        val current = _documents.value.toMutableList()
        current.add(0, copyDoc)
        _documents.value = current.sortedByDescending { it.updatedAt }
        persistToDiskLocked()
        copyDoc
    }

    fun filterAndSort(
        query: String,
        tag: String? = null,
        sortOrder: DocumentSortOrder = DocumentSortOrder.NEWEST
    ): List<Document> {
        val filtered = search(query, tag)
        return when (sortOrder) {
            DocumentSortOrder.NEWEST -> filtered.sortedByDescending { it.updatedAt }
            DocumentSortOrder.OLDEST -> filtered.sortedBy { it.updatedAt }
            DocumentSortOrder.NAME_ASC -> filtered.sortedBy { it.title.lowercase() }
            DocumentSortOrder.NAME_DESC -> filtered.sortedByDescending { it.title.lowercase() }
            DocumentSortOrder.SIZE_DESC -> filtered.sortedByDescending { it.fileSize }
        }
    }

    fun search(query: String, tag: String? = null): List<Document> {
        return _documents.value.filter { doc ->
            val matchQuery = if (query.isBlank()) true else {
                doc.title.contains(query, ignoreCase = true) ||
                    (doc.ocrContent?.contains(query, ignoreCase = true) == true) ||
                    doc.tags.any { it.contains(query, ignoreCase = true) }
            }
            val matchTag = if (tag.isNullOrBlank() || tag.equals("Semua", true) || tag.equals("All", true)) true else {
                if (tag.equals("Favorit", true) || tag.equals("Starred", true)) {
                    doc.isStarred
                } else {
                    doc.tags.any { it.equals(tag, ignoreCase = true) }
                }
            }
            matchQuery && matchTag
        }
    }
}
