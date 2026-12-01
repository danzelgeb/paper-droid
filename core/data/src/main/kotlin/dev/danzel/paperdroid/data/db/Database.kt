package dev.danzel.paperdroid.data.db

import android.content.Context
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
data class QueryMetaEntity(val serverId: String, val queryKey: String, val totalCount: Int, val filledAt: Long, val viewedAt: Long)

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
    @Query("DELETE FROM document WHERE serverId = :sid AND id = :id") suspend fun deleteDocumentRow(sid: String, id: Int)
    @Query("DELETE FROM query_order WHERE serverId = :sid AND documentId = :id") suspend fun deleteDocumentOrder(sid: String, id: Int)

    @Transaction
    suspend fun deleteDocument(sid: String, id: Int) { deleteDocumentRow(sid, id); deleteDocumentOrder(sid, id) }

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
    @Upsert suspend fun upsertMeta(m: QueryMetaEntity)

    @Transaction
    suspend fun writePage(sid: String, key: String, offset: Int, docs: List<DocumentEntity>, total: Int, now: Long, firstPage: Boolean) {
        upsertDocuments(docs)
        insertOrder(docs.mapIndexed { i, d -> QueryOrderEntity(sid, key, offset + i, d.id) })
        if (firstPage) truncateOrder(sid, key, total)
        upsertMeta(QueryMetaEntity(sid, key, total, now, now))
    }

    // notes
    @Query("SELECT data FROM document_note WHERE serverId = :sid AND documentId = :id") fun observeNotes(sid: String, id: Int): Flow<String?>
    @Upsert suspend fun upsertNotes(n: NotesEntity)

    // files
    @Query("SELECT * FROM file WHERE serverId = :sid AND versionId = :v AND kind = :kind") suspend fun file(sid: String, v: Int, kind: String): FileEntity?
    @Upsert suspend fun upsertFile(f: FileEntity)
    @Query("DELETE FROM file WHERE serverId = :sid AND versionId = :v AND kind = :kind") suspend fun deleteFile(sid: String, v: Int, kind: String)
    @Query("UPDATE file SET lastAccessedAt = :now WHERE serverId = :sid AND versionId = :v AND kind = :kind")
    suspend fun touchFile(sid: String, v: Int, kind: String, now: Long)
    @Query("SELECT * FROM file ORDER BY lastAccessedAt ASC") suspend fun filesLru(): List<FileEntity>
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

    @Transaction
    suspend fun wipeServer(sid: String) {
        wipeElements(sid); wipeSingletons(sid); wipeDocuments(sid); wipeOrder(sid); wipeMeta(sid); wipeNotes(sid); wipeFiles(sid)
    }

    @Query("DELETE FROM query_order") suspend fun clearAllOrder()
    @Query("DELETE FROM query_meta") suspend fun clearAllMeta()
    @Query("DELETE FROM document") suspend fun clearAllDocuments()
    @Query("DELETE FROM file") suspend fun clearAllFiles()
}

@Database(
    entities = [
        ServerEntity::class, ElementEntity::class, SingletonEntity::class, DocumentEntity::class,
        QueryOrderEntity::class, QueryMetaEntity::class, NotesEntity::class, FileEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun cache(): CacheDao

    companion object {
        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "paper-droid.sqlite").build()
    }
}
