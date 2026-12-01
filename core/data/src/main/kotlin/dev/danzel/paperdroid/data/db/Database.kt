package dev.danzel.paperdroid.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Stored server connection (spec 02 §4.2 `server`). Token lives in [dev.danzel.paperdroid.data.SecretStore]. */
@Entity(tableName = "server", primaryKeys = ["id"])
data class ServerEntity(
    val id: String,
    val url: String,
    val friendlyName: String?,
    val userJson: String?,
    val extraHeadersJson: String,
    val identityName: String?,
    val authMethod: String,
    val needsAuth: Boolean,
    val apiVersion: Int?,
    val backendVersion: String?,
    val defaultUploadTagsJson: String = "[]",
    val sortIndex: Long = System.currentTimeMillis(),
    /** [dev.danzel.paperdroid.data.OfflineMode] name. */
    @ColumnInfo(defaultValue = "RECENT") val offlineMode: String = "RECENT",
    @ColumnInfo(defaultValue = "0") val syncOverCellular: Boolean = false,
)

/** Master data of all kinds; `data` is the full JSON object. */
@Entity(tableName = "element", primaryKeys = ["serverId", "kind", "id"])
data class ElementEntity(val serverId: String, val kind: String, val id: Int, val name: String, val data: String)

@Entity(tableName = "singleton", primaryKeys = ["serverId", "key"])
data class SingletonEntity(val serverId: String, val key: String, val data: String)

@Entity(tableName = "document", primaryKeys = ["serverId", "id"], indices = [Index("serverId", "asn")])
data class DocumentEntity(
    val serverId: String,
    val id: Int,
    val title: String,
    val asn: Int?,
    val modified: Long?,
    val detailFetchedAt: Long?,
    val data: String,
)

@Entity(
    tableName = "query_order",
    primaryKeys = ["serverId", "queryKey", "position"],
    indices = [Index(value = ["serverId", "queryKey", "documentId"], unique = true)],
)
data class QueryOrderEntity(val serverId: String, val queryKey: String, val position: Int, val documentId: Int)

@Entity(tableName = "query_meta", primaryKeys = ["serverId", "queryKey"])
data class QueryMetaEntity(
    val serverId: String,
    val queryKey: String,
    val totalCount: Int,
    val filledAt: Long,
    val viewedAt: Long,
    /** Query params incl. `ordering` as JSON `[[k,v],…]`; lets sync re-fetch membership and filter locally. */
    @ColumnInfo(defaultValue = "") val paramsJson: String = "",
)

/** "Keep offline" marks (spec 02 §4.2); savedViewId 0 = kept individually. */
@Entity(tableName = "kept_offline", primaryKeys = ["serverId", "documentId", "savedViewId"])
data class KeptOfflineEntity(val serverId: String, val documentId: Int, val savedViewId: Int)

@Entity(tableName = "kept_offline_view", primaryKeys = ["serverId", "savedViewId"])
data class KeptOfflineViewEntity(val serverId: String, val savedViewId: Int)

@Entity(tableName = "sync_state", primaryKeys = ["serverId"])
data class SyncStateEntity(
    val serverId: String,
    val deltaWatermark: Long? = null,
    val seededAt: Long? = null,
    val libraryCoverageAt: Long? = null,
    val lastReconcileAt: Long? = null,
    val lastSweepAt: Long? = null,
    val lastSuccessfulSyncAt: Long? = null,
)

/** Last failure per sync step or query (spec 02 §4.2 `query_sync_error`), shown on the Offline & Sync screen. */
@Entity(tableName = "sync_error", primaryKeys = ["serverId", "scope"])
data class SyncErrorEntity(val serverId: String, val scope: String, val message: String, val at: Long)

/** Documents deleted locally; list fetches started before [deletedAt] must not resurrect them (spec 02 §4.3). */
@Entity(tableName = "delete_log", primaryKeys = ["serverId", "documentId"])
data class DeleteLogEntity(val serverId: String, val documentId: Int, val deletedAt: Long)

@Entity(tableName = "document_note", primaryKeys = ["serverId", "documentId"])
data class NotesEntity(val serverId: String, val documentId: Int, val data: String)

@Entity(tableName = "file", primaryKeys = ["serverId", "versionId", "kind"])
data class FileEntity(
    val serverId: String,
    val versionId: Int,
    val kind: String,
    val documentId: Int,
    val size: Long,
    val modified: Long?,
    val checksum: String?,
    val storedAt: Long,
    val lastAccessedAt: Long,
)

data class OrderedDocument(val position: Int, val documentId: Int, val data: String?)

@Dao
interface ServerDao {
    @Query("SELECT * FROM server ORDER BY sortIndex") fun observeAll(): Flow<List<ServerEntity>>
    @Query("SELECT * FROM server ORDER BY sortIndex") suspend fun all(): List<ServerEntity>
    @Query("SELECT * FROM server WHERE id = :id") suspend fun get(id: String): ServerEntity?
    @Upsert suspend fun upsert(s: ServerEntity)
    @Query("DELETE FROM server WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface CacheDao {
    // elements
    @Query("SELECT * FROM element WHERE serverId = :sid AND kind = :kind")
    fun observeElements(sid: String, kind: String): Flow<List<ElementEntity>>

    @Upsert suspend fun upsertElements(e: List<ElementEntity>)
    @Query("DELETE FROM element WHERE serverId = :sid AND kind = :kind") suspend fun clearElements(sid: String, kind: String)
    @Query("DELETE FROM element WHERE serverId = :sid AND kind = :kind AND id = :id") suspend fun deleteElement(sid: String, kind: String, id: Int)

    @Transaction
    suspend fun replaceElements(sid: String, kind: String, e: List<ElementEntity>) { clearElements(sid, kind); upsertElements(e) }

    // singletons
    @Query("SELECT data FROM singleton WHERE serverId = :sid AND `key` = :key") fun observeSingleton(sid: String, key: String): Flow<String?>
    @Query("SELECT data FROM singleton WHERE serverId = :sid AND `key` = :key") suspend fun singleton(sid: String, key: String): String?
    @Upsert suspend fun upsertSingleton(s: SingletonEntity)

    // documents
    @Upsert suspend fun upsertDocuments(d: List<DocumentEntity>)
    @Query("SELECT * FROM document WHERE serverId = :sid AND id = :id") fun observeDocument(sid: String, id: Int): Flow<DocumentEntity?>
    @Query("SELECT * FROM document WHERE serverId = :sid AND id = :id") suspend fun document(sid: String, id: Int): DocumentEntity?
    @Query("SELECT * FROM document WHERE serverId = :sid AND asn = :asn LIMIT 1") suspend fun documentByAsn(sid: String, asn: Int): DocumentEntity?
    @Query("SELECT * FROM document WHERE serverId = :sid AND id IN (:ids)") suspend fun documents(sid: String, ids: List<Int>): List<DocumentEntity>
    @Query("SELECT id FROM document WHERE serverId = :sid") suspend fun documentIds(sid: String): List<Int>
    @Query("SELECT COUNT(*) FROM document WHERE serverId = :sid") suspend fun documentCount(sid: String): Int
    @Query("SELECT MAX(modified) FROM document WHERE serverId = :sid") suspend fun newestModified(sid: String): Long?
    /** Documents whose list row lacks content/notes, newest first (fill phase). */
    @Query("SELECT * FROM document WHERE serverId = :sid ORDER BY modified DESC") suspend fun allDocuments(sid: String): List<DocumentEntity>
    @Query("SELECT DISTINCT queryKey FROM query_order WHERE serverId = :sid AND documentId = :id") suspend fun queriesContaining(sid: String, id: Int): List<String>
    @Query("DELETE FROM document WHERE serverId = :sid AND id = :id") suspend fun deleteDocumentRow(sid: String, id: Int)
    @Query("DELETE FROM query_order WHERE serverId = :sid AND documentId = :id") suspend fun deleteDocumentOrder(sid: String, id: Int)

    @Upsert suspend fun logDelete(e: DeleteLogEntity)
    @Query("SELECT documentId FROM delete_log WHERE serverId = :sid AND deletedAt >= :since") suspend fun deletedSince(sid: String, since: Long): List<Int>
    @Query("DELETE FROM delete_log WHERE deletedAt < :before") suspend fun pruneDeleteLog(before: Long)

    /** Removes the row and closes the gaps it leaves in every list (positions stay dense). */
    @Transaction
    suspend fun deleteDocument(sid: String, id: Int, logAt: Long? = null) {
        for (key in queriesContaining(sid, id)) removeFromQuery(sid, key, id)
        deleteDocumentRow(sid, id)
        deleteKept(sid, id)
        logAt?.let { logDelete(DeleteLogEntity(sid, id, it)) }
    }

    @Query("SELECT position FROM query_order WHERE serverId = :sid AND queryKey = :key AND documentId = :id") suspend fun positionOf(sid: String, key: String, id: Int): Int?
    @Query("DELETE FROM query_order WHERE serverId = :sid AND queryKey = :key AND documentId = :id") suspend fun deleteOrderRow(sid: String, key: String, id: Int)
    // Two-step shift: positions are part of the primary key, so move them through negative values first.
    @Query("UPDATE query_order SET position = -position - 1 WHERE serverId = :sid AND queryKey = :key AND position > :pos") suspend fun shiftOut(sid: String, key: String, pos: Int)
    @Query("UPDATE query_order SET position = -position - 2 WHERE serverId = :sid AND queryKey = :key AND position < 0") suspend fun shiftIn(sid: String, key: String)
    @Query("UPDATE query_meta SET totalCount = MAX(totalCount - 1, 0) WHERE serverId = :sid AND queryKey = :key") suspend fun decrementTotal(sid: String, key: String)

    @Transaction
    suspend fun removeFromQuery(sid: String, key: String, id: Int) {
        val pos = positionOf(sid, key, id) ?: return
        deleteOrderRow(sid, key, id)
        shiftOut(sid, key, pos)
        shiftIn(sid, key)
        decrementTotal(sid, key)
    }

    // query order
    @Query(
        """SELECT q.position AS position, q.documentId AS documentId, d.data AS data
           FROM query_order q LEFT JOIN document d ON d.serverId = q.serverId AND d.id = q.documentId
           WHERE q.serverId = :sid AND q.queryKey = :key ORDER BY q.position"""
    )
    fun observeQuery(sid: String, key: String): Flow<List<OrderedDocument>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertOrder(rows: List<QueryOrderEntity>)
    @Query("DELETE FROM query_order WHERE serverId = :sid AND queryKey = :key AND position >= :from")
    suspend fun truncateOrder(sid: String, key: String, from: Int)

    @Query("SELECT * FROM query_meta WHERE serverId = :sid AND queryKey = :key") fun observeMeta(sid: String, key: String): Flow<QueryMetaEntity?>
    @Query("SELECT * FROM query_meta WHERE serverId = :sid AND queryKey = :key") suspend fun meta(sid: String, key: String): QueryMetaEntity?
    @Query("SELECT * FROM query_meta WHERE serverId = :sid") suspend fun allMeta(sid: String): List<QueryMetaEntity>
    @Upsert suspend fun upsertMeta(m: QueryMetaEntity)
    @Query("UPDATE query_meta SET viewedAt = :now WHERE serverId = :sid AND queryKey = :key") suspend fun markViewed(sid: String, key: String, now: Long)
    @Query("DELETE FROM query_order WHERE serverId = :sid AND queryKey = :key") suspend fun clearOrder(sid: String, key: String)
    @Query("DELETE FROM query_meta WHERE serverId = :sid AND queryKey = :key") suspend fun deleteMeta(sid: String, key: String)

    @Transaction
    suspend fun dropQuery(sid: String, key: String) { clearOrder(sid, key); deleteMeta(sid, key) }

    /** Writes one fetched page; documents deleted since [fetchStartedAt] are skipped (spec 02 §4.3). */
    @Transaction
    suspend fun writePage(
        sid: String, key: String, offset: Int, docs: List<DocumentEntity>, total: Int, now: Long, firstPage: Boolean,
        paramsJson: String, fetchStartedAt: Long = now,
    ) {
        val deleted = deletedSince(sid, fetchStartedAt).toSet()
        val keep = docs.filter { it.id !in deleted }
        upsertDocuments(keep)
        insertOrder(keep.mapIndexed { i, d -> QueryOrderEntity(sid, key, offset + i, d.id) })
        if (firstPage) truncateOrder(sid, key, total)
        val viewed = meta(sid, key)?.viewedAt ?: now
        upsertMeta(QueryMetaEntity(sid, key, total, now, viewed, paramsJson))
    }

    /** Replaces a list's complete order (membership sweep, spec 02 §5.1 reconcile). */
    @Transaction
    suspend fun replaceOrder(sid: String, key: String, ids: List<Int>, now: Long, paramsJson: String, fetchStartedAt: Long) {
        val deleted = deletedSince(sid, fetchStartedAt).toSet()
        val keep = ids.filter { it !in deleted }
        clearOrder(sid, key)
        insertOrder(keep.mapIndexed { i, id -> QueryOrderEntity(sid, key, i, id) })
        val viewed = meta(sid, key)?.viewedAt ?: 0
        upsertMeta(QueryMetaEntity(sid, key, keep.size, now, viewed, paramsJson))
    }

    /** Keeps the first [keep] rows of a list ("recently viewed" trimming of long, unvisited lists). */
    @Query("DELETE FROM query_order WHERE serverId = :sid AND queryKey = :key AND position >= :keep") suspend fun trimOrder(sid: String, key: String, keep: Int)

    /** Document rows no list and no keep-offline mark refers to. */
    @Query(
        """DELETE FROM document WHERE serverId = :sid AND (detailFetchedAt IS NULL OR detailFetchedAt < :olderThan)
           AND id NOT IN (SELECT documentId FROM query_order WHERE serverId = :sid)
           AND id NOT IN (SELECT documentId FROM kept_offline WHERE serverId = :sid)"""
    )
    suspend fun deleteOrphans(sid: String, olderThan: Long): Int

    // keep offline
    @Query("SELECT DISTINCT documentId FROM kept_offline WHERE serverId = :sid") fun observeKeptIds(sid: String): Flow<List<Int>>
    @Query("SELECT DISTINCT documentId FROM kept_offline WHERE serverId = :sid") suspend fun keptIds(sid: String): List<Int>
    @Query("SELECT savedViewId FROM kept_offline_view WHERE serverId = :sid") fun observeKeptViews(sid: String): Flow<List<Int>>
    @Query("SELECT savedViewId FROM kept_offline_view WHERE serverId = :sid") suspend fun keptViews(sid: String): List<Int>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertKept(rows: List<KeptOfflineEntity>)
    @Query("DELETE FROM kept_offline WHERE serverId = :sid AND documentId = :id AND savedViewId = 0") suspend fun unkeepSingle(sid: String, id: Int)
    @Query("DELETE FROM kept_offline WHERE serverId = :sid AND documentId = :id") suspend fun deleteKept(sid: String, id: Int)
    @Query("DELETE FROM kept_offline WHERE serverId = :sid AND savedViewId = :view") suspend fun unkeepViewDocs(sid: String, view: Int)
    @Upsert suspend fun keepView(v: KeptOfflineViewEntity)
    @Query("DELETE FROM kept_offline_view WHERE serverId = :sid AND savedViewId = :view") suspend fun unkeepViewRow(sid: String, view: Int)

    @Transaction
    suspend fun unkeepView(sid: String, view: Int) { unkeepViewRow(sid, view); unkeepViewDocs(sid, view) }

    @Transaction
    suspend fun replaceKeptForView(sid: String, view: Int, ids: List<Int>) { unkeepViewDocs(sid, view); insertKept(ids.map { KeptOfflineEntity(sid, it, view) }) }

    @Query(
        """SELECT 0 AS position, d.id AS documentId, d.data AS data FROM document d
           WHERE d.serverId = :sid AND d.id IN (SELECT documentId FROM kept_offline WHERE serverId = :sid) ORDER BY d.modified DESC"""
    )
    fun observeKeptDocuments(sid: String): Flow<List<OrderedDocument>>

    // sync bookkeeping
    @Query("SELECT * FROM sync_state WHERE serverId = :sid") suspend fun syncState(sid: String): SyncStateEntity?
    @Query("SELECT * FROM sync_state WHERE serverId = :sid") fun observeSyncState(sid: String): Flow<SyncStateEntity?>
    @Upsert suspend fun upsertSyncState(s: SyncStateEntity)
    @Upsert suspend fun upsertSyncError(e: SyncErrorEntity)
    @Query("DELETE FROM sync_error WHERE serverId = :sid AND scope = :scope") suspend fun clearSyncError(sid: String, scope: String)
    @Query("SELECT * FROM sync_error WHERE serverId = :sid ORDER BY at DESC") fun observeSyncErrors(sid: String): Flow<List<SyncErrorEntity>>

    // notes
    @Query("SELECT data FROM document_note WHERE serverId = :sid AND documentId = :id") fun observeNotes(sid: String, id: Int): Flow<String?>
    @Query("SELECT data FROM document_note WHERE serverId = :sid AND documentId = :id") suspend fun notes(sid: String, id: Int): String?
    @Upsert suspend fun upsertNotes(n: NotesEntity)

    // files
    @Query("SELECT * FROM file WHERE serverId = :sid AND versionId = :v AND kind = :kind") suspend fun file(sid: String, v: Int, kind: String): FileEntity?
    @Upsert suspend fun upsertFile(f: FileEntity)
    @Query("DELETE FROM file WHERE serverId = :sid AND versionId = :v AND kind = :kind") suspend fun deleteFile(sid: String, v: Int, kind: String)
    @Query("UPDATE file SET lastAccessedAt = :now WHERE serverId = :sid AND versionId = :v AND kind = :kind")
    suspend fun touchFile(sid: String, v: Int, kind: String, now: Long)
    /**
     * Files the 500 MB budget applies to, oldest access first: kept-offline documents and the
     * libraries of "whole library" servers are exempt (spec 02 §5.5).
     */
    @Query(
        """SELECT f.* FROM file f JOIN server s ON s.id = f.serverId
           WHERE s.offlineMode != 'LIBRARY'
             AND NOT EXISTS (SELECT 1 FROM kept_offline k WHERE k.serverId = f.serverId AND k.documentId = f.documentId)
           ORDER BY f.lastAccessedAt ASC"""
    )
    suspend fun evictableFilesLru(): List<FileEntity>
    @Query("SELECT * FROM file") suspend fun allFiles(): List<FileEntity>
    @Query("SELECT DISTINCT documentId FROM file WHERE serverId = :sid") fun observeFileDocIds(sid: String): Flow<List<Int>>
    @Query("SELECT COUNT(*) FROM file WHERE serverId = :sid") fun observeFileCount(sid: String): Flow<Int>
    @Query("SELECT COALESCE(SUM(size), 0) FROM file WHERE serverId = :sid") fun observeServerFileSize(sid: String): Flow<Long>
    @Query("DELETE FROM file WHERE serverId = :sid AND documentId NOT IN (SELECT documentId FROM kept_offline WHERE serverId = :sid)")
    suspend fun deleteUnkeptFiles(sid: String)
    @Query("SELECT * FROM file WHERE serverId = :sid AND documentId NOT IN (SELECT documentId FROM kept_offline WHERE serverId = :sid)")
    suspend fun unkeptFiles(sid: String): List<FileEntity>
    @Query("SELECT COALESCE(SUM(size), 0) FROM file") suspend fun totalFileSize(): Long
    @Query("SELECT COALESCE(SUM(size), 0) FROM file") fun observeTotalFileSize(): Flow<Long>

    // wipe per server
    @Query("DELETE FROM element WHERE serverId = :sid") suspend fun wipeElements(sid: String)
    @Query("DELETE FROM singleton WHERE serverId = :sid") suspend fun wipeSingletons(sid: String)
    @Query("DELETE FROM document WHERE serverId = :sid") suspend fun wipeDocuments(sid: String)
    @Query("DELETE FROM query_order WHERE serverId = :sid") suspend fun wipeOrder(sid: String)
    @Query("DELETE FROM query_meta WHERE serverId = :sid") suspend fun wipeMeta(sid: String)
    @Query("DELETE FROM document_note WHERE serverId = :sid") suspend fun wipeNotes(sid: String)
    @Query("DELETE FROM file WHERE serverId = :sid") suspend fun wipeFiles(sid: String)
    @Query("DELETE FROM kept_offline WHERE serverId = :sid") suspend fun wipeKept(sid: String)
    @Query("DELETE FROM kept_offline_view WHERE serverId = :sid") suspend fun wipeKeptViews(sid: String)
    @Query("DELETE FROM sync_state WHERE serverId = :sid") suspend fun wipeSyncState(sid: String)
    @Query("DELETE FROM sync_error WHERE serverId = :sid") suspend fun wipeSyncErrors(sid: String)
    @Query("DELETE FROM delete_log WHERE serverId = :sid") suspend fun wipeDeleteLog(sid: String)

    @Transaction
    suspend fun wipeServer(sid: String) {
        wipeElements(sid); wipeSingletons(sid); wipeDocuments(sid); wipeOrder(sid); wipeMeta(sid); wipeNotes(sid); wipeFiles(sid)
        wipeKept(sid); wipeKeptViews(sid); wipeSyncState(sid); wipeSyncErrors(sid); wipeDeleteLog(sid)
    }

    @Query("DELETE FROM query_order") suspend fun clearAllOrder()
    @Query("DELETE FROM query_meta") suspend fun clearAllMeta()
    @Query("DELETE FROM document") suspend fun clearAllDocuments()
    @Query("DELETE FROM file") suspend fun clearAllFiles()
    /** "Clear cache" forgets sync progress too, so the next sync seeds again. */
    @Query("DELETE FROM sync_state") suspend fun clearAllSyncState()
}

@Database(
    entities = [
        ServerEntity::class, ElementEntity::class, SingletonEntity::class, DocumentEntity::class,
        QueryOrderEntity::class, QueryMetaEntity::class, NotesEntity::class, FileEntity::class,
        KeptOfflineEntity::class, KeptOfflineViewEntity::class, SyncStateEntity::class, SyncErrorEntity::class,
        DeleteLogEntity::class,
    ],
    version = 2,
    exportSchema = true,
    // Migrations are additive only (spec 02 §4.2).
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun cache(): CacheDao

    companion object {
        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "paper-droid.sqlite").build()
    }
}
