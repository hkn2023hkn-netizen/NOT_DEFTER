package com.hakan.notdefteri.data

import android.content.Context
import com.hakan.notdefteri.alarm.AlarmScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.File

/**
 * Tüm notlar ve görevler SQLite veritabanında saklanır. Her değişiklik anında diske yazılır.
 * Silinen öğeler önce çöp kutusuna gider ve 30 gün sonra kalıcı olarak silinir.
 */
object Repository {
    private const val TRASH_DAYS = 30L

    lateinit var appContext: Context
        private set
    private lateinit var db: Db
    private val _items = MutableStateFlow<List<Item>>(emptyList())

    /** Çöp kutusundakiler dahil tüm öğeler. */
    val items: StateFlow<List<Item>> = _items

    private val _depots = MutableStateFlow<List<Depot>>(emptyList())

    /** Kullanıcının oluşturduğu depolar, oluşturulma sırasına göre. */
    val depots: StateFlow<List<Depot>> = _depots

    @Synchronized
    fun init(context: Context) {
        if (::db.isInitialized) return
        appContext = context.applicationContext
        db = Db(appContext)
        migrateFromJson()
        _items.value = db.all()
        _depots.value = db.allDepots()
        rescueOrphans()
        purgeOldTrash()
    }

    /** Var olmayan bir depoya bağlı kalmış öğeleri ana listeye geri getirir; böylece hiçbir not kaybolmaz. */
    private fun rescueOrphans() {
        val ids = _depots.value.map { it.id }.toSet()
        val orphans = _items.value.filter { it.archived && it.depotId !in ids }
        if (orphans.isEmpty()) return
        val fixed = orphans.map { it.copy(archived = false, depotId = 0) }
        db.putAll(fixed)
        _items.value = _items.value.filterNot { o -> fixed.any { it.id == o.id } } + fixed
    }

    val photoDir: File
        get() = File(appContext.filesDir, "photos").apply { mkdirs() }

    val docDir: File
        get() = File(appContext.filesDir, "docs").apply { mkdirs() }

    val audioDir: File
        get() = File(appContext.filesDir, "audio").apply { mkdirs() }

    /** Sürüm 1'deki items.json dosyasını veritabanına taşır. */
    private fun migrateFromJson() {
        val file = File(appContext.filesDir, "items.json")
        if (!file.exists()) return
        try {
            val arr = JSONArray(file.readText())
            val list = List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val photosJson = o.optJSONArray("photos") ?: JSONArray()
                Item(
                    id = o.getInt("id"),
                    type = runCatching { ItemType.valueOf(o.optString("type")) }.getOrDefault(ItemType.NOTE),
                    title = o.optString("title"),
                    content = o.optString("content"),
                    photos = List(photosJson.length()) { photosJson.getString(it) },
                    dueAt = if (o.has("dueAt")) o.getLong("dueAt") else null,
                    remindBeforeMinutes = o.optInt("remindBeforeMinutes", 0),
                    alarmAtDue = o.optBoolean("alarmAtDue", true),
                    done = o.optBoolean("done", false),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("createdAt", System.currentTimeMillis()),
                )
            }
            db.putAll(list)
            file.renameTo(File(appContext.filesDir, "items.json.yedek"))
        } catch (e: Exception) {
            // Bozuk dosya: olduğu gibi bırak
        }
    }

    fun get(id: Int): Item? = _items.value.firstOrNull { it.id == id }

    @Synchronized
    fun newId(): Int = (_items.value.maxOfOrNull { it.id } ?: 0) + 1

    /** Kaydeder. Alarm alanları değiştiyse alarmları yeniden kurar. */
    @Synchronized
    fun upsert(item: Item) {
        val old = get(item.id)
        db.put(item)
        _items.value = _items.value.filterNot { it.id == item.id } + item
        val alarmChanged = old == null || old.dueAt != item.dueAt || old.remindBeforeMinutes != item.remindBeforeMinutes ||
            old.alarmAtDue != item.alarmAtDue || old.done != item.done || old.deletedAt != item.deletedAt
        if (alarmChanged) AlarmScheduler.schedule(appContext, item)
    }

    @Synchronized
    fun addAll(newItems: List<Item>) {
        db.putAll(newItems)
        _items.value = _items.value.filterNot { o -> newItems.any { it.id == o.id } } + newItems
        newItems.forEach { AlarmScheduler.schedule(appContext, it) }
    }

    /** Öğedeki artık kullanılmayan fotoğraf ve ses dosyalarını siler. */
    fun deleteUnusedPhotos(paths: Collection<String>) {
        val used = _items.value.flatMap { it.photos + it.audios + it.files }.toSet()
        paths.filterNot { it in used }.forEach { File(it).delete() }
    }

    fun moveToTrash(id: Int) {
        val item = get(id) ?: return
        upsert(item.copy(deletedAt = System.currentTimeMillis(), pinned = false))
    }

    fun restore(id: Int) {
        val item = get(id) ?: return
        upsert(item.copy(deletedAt = null))
    }

    @Synchronized
    fun deleteForever(id: Int) {
        val item = get(id) ?: return
        AlarmScheduler.cancel(appContext, item)
        db.remove(id)
        _items.value = _items.value.filterNot { it.id == id }
        deleteUnusedPhotos(item.photos + item.audios + item.files)
    }

    fun emptyTrash() {
        _items.value.filter { it.deletedAt != null }.forEach { deleteForever(it.id) }
    }

    private fun purgeOldTrash() {
        val limit = System.currentTimeMillis() - TRASH_DAYS * 24 * 60 * 60 * 1000
        _items.value.filter { (it.deletedAt ?: Long.MAX_VALUE) < limit }.forEach { deleteForever(it.id) }
    }

    fun setDone(id: Int, done: Boolean) {
        val item = get(id) ?: return
        upsert(item.copy(done = done, updatedAt = System.currentTimeMillis()))
    }

    fun togglePinned(id: Int) {
        val item = get(id) ?: return
        upsert(item.copy(pinned = !item.pinned))
    }

    fun setArchived(id: Int, archived: Boolean) {
        val item = get(id) ?: return
        upsert(item.copy(archived = archived, pinned = if (archived) false else item.pinned))
    }

    // ---- Depolar ----

    fun depot(id: Int): Depot? = _depots.value.firstOrNull { it.id == id }

    /** Yeni depo oluşturur ve kimliğini döndürür. */
    @Synchronized
    fun createDepot(name: String): Int {
        val id = (_depots.value.maxOfOrNull { it.id } ?: 0) + 1
        val depot = Depot(id = id, name = name.trim().ifBlank { "Depo $id" })
        db.putDepot(depot)
        _depots.value = _depots.value + depot
        return id
    }

    @Synchronized
    fun renameDepot(id: Int, name: String) {
        val depot = depot(id) ?: return
        val renamed = depot.copy(name = name.trim().ifBlank { depot.name })
        db.putDepot(renamed)
        _depots.value = _depots.value.map { if (it.id == id) renamed else it }
    }

    /**
     * Depoyu siler; içindeki notlar ve görevler ana listeye geri döner, hiçbiri silinmez.
     * Şifreli depoda önce notların şifresi çözülür; çözülemezse depo silinmez ve false döner.
     */
    @Synchronized
    fun deleteDepot(id: Int): Boolean {
        if (com.hakan.notdefteri.security.PinVault.isSecure(id) &&
            !com.hakan.notdefteri.security.PinVault.decryptDepot(id)) return false
        _items.value.filter { it.archived && it.depotId == id }.forEach {
            upsert(it.copy(archived = false, depotId = 0))
        }
        db.removeDepot(id)
        _depots.value = _depots.value.filterNot { it.id == id }
        return true
    }

    /** Öğeyi verilen depoya taşır. */
    fun moveToDepot(itemId: Int, depotId: Int) {
        val item = get(itemId) ?: return
        upsert(item.copy(archived = true, depotId = depotId, pinned = false))
    }

    fun toggleFavorite(id: Int) {
        val item = get(id) ?: return
        upsert(item.copy(favorite = !item.favorite))
    }
}
