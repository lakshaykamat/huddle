package com.example.huddle.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.huddle.mergeMessages
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.format.DateTimeFormatterBuilder
import java.time.Instant
import java.util.UUID

@Entity(primaryKeys = ["owner", "id"])
data class CachedChat(val owner: String, val id: String, val json: String)

@Entity(primaryKeys = ["owner", "id"], indices = [Index(value = ["owner", "conversationId"])])
data class CachedMessage(val owner: String, val id: String, val conversationId: String, val json: String)

@Entity(primaryKeys = ["owner", "clientId"], indices = [Index(value = ["owner", "conversationId"])])
data class OutboxMessage(val owner: String, val clientId: String, val conversationId: String,
    val text: String, val replyTo: String?, val createdAt: String, val failure: String? = null)

@Entity(primaryKeys = ["owner", "conversationId"])
data class SyncPosition(val owner: String, val conversationId: String, val syncedAt: String)

@Entity
data class CachedAccount(@PrimaryKey val owner: String, val json: String)

@Entity(primaryKeys = ["owner", "id"])
data class CachedProfile(val owner: String, val id: String, val json: String, val cachedAt: Long)

@Entity(primaryKeys = ["owner", "conversationId"])
data class PendingRead(val owner: String, val conversationId: String, val messageId: String, val createdAt: String)

@Dao
interface OfflineDao {
    @Query("SELECT * FROM CachedAccount WHERE owner = :owner") suspend fun account(owner: String): CachedAccount?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun account(row: CachedAccount)
    @Query("SELECT * FROM CachedProfile WHERE owner = :owner AND id = :id") suspend fun profile(owner: String, id: String): CachedProfile?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun profile(row: CachedProfile)
    @Query("SELECT * FROM CachedChat WHERE owner = :owner") fun watchChats(owner: String): Flow<List<CachedChat>>
    @Query("SELECT * FROM CachedChat WHERE owner = :owner") suspend fun chats(owner: String): List<CachedChat>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun chats(rows: List<CachedChat>)
    @Query("DELETE FROM CachedChat WHERE owner = :owner") suspend fun clearChats(owner: String)
    @Query("SELECT * FROM CachedMessage WHERE owner = :owner AND conversationId = :id")
    fun watchMessages(owner: String, id: String): Flow<List<CachedMessage>>
    @Query("SELECT * FROM CachedMessage WHERE owner = :owner AND id = :id")
    suspend fun message(owner: String, id: String): CachedMessage?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun message(row: CachedMessage)
    @Query("SELECT * FROM OutboxMessage WHERE owner = :owner AND conversationId = :id")
    fun watchOutbox(owner: String, id: String): Flow<List<OutboxMessage>>
    @Query("SELECT * FROM OutboxMessage WHERE owner = :owner AND failure IS NULL ORDER BY createdAt, clientId")
    suspend fun pending(owner: String): List<OutboxMessage>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun outbox(row: OutboxMessage)
    @Query("DELETE FROM OutboxMessage WHERE owner = :owner AND clientId = :clientId")
    suspend fun removeOutbox(owner: String, clientId: String)
    @Query("SELECT * FROM SyncPosition WHERE owner = :owner AND conversationId = :id")
    suspend fun position(owner: String, id: String): SyncPosition?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun position(row: SyncPosition)
    @Query("DELETE FROM CachedMessage WHERE owner = :owner AND conversationId NOT IN (:ids)")
    suspend fun removeMissingMessages(owner: String, ids: List<String>)
    @Query("DELETE FROM OutboxMessage WHERE owner = :owner AND conversationId NOT IN (:ids)")
    suspend fun removeMissingOutbox(owner: String, ids: List<String>)
    @Query("DELETE FROM SyncPosition WHERE owner = :owner AND conversationId NOT IN (:ids)")
    suspend fun removeMissingPositions(owner: String, ids: List<String>)
    @Query("DELETE FROM CachedMessage WHERE owner = :owner") suspend fun clearMessages(owner: String)
    @Query("DELETE FROM OutboxMessage WHERE owner = :owner") suspend fun clearOutbox(owner: String)
    @Query("DELETE FROM SyncPosition WHERE owner = :owner") suspend fun clearPositions(owner: String)
    @Query("DELETE FROM CachedAccount WHERE owner = :owner") suspend fun clearAccount(owner: String)
    @Query("DELETE FROM CachedProfile WHERE owner = :owner") suspend fun clearProfiles(owner: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun read(row: PendingRead)
    @Query("SELECT * FROM PendingRead WHERE owner = :owner AND conversationId = :id")
    suspend fun read(owner: String, id: String): PendingRead?
    @Query("SELECT * FROM PendingRead WHERE owner = :owner") suspend fun reads(owner: String): List<PendingRead>
    @Query("DELETE FROM PendingRead WHERE owner = :owner AND conversationId = :id AND messageId = :messageId")
    suspend fun removeRead(owner: String, id: String, messageId: String)
    @Query("DELETE FROM PendingRead WHERE owner = :owner") suspend fun clearReads(owner: String)
    @Query("DELETE FROM PendingRead WHERE owner = :owner AND conversationId NOT IN (:ids)")
    suspend fun removeMissingReads(owner: String, ids: List<String>)
}

@Database(entities = [CachedChat::class, CachedMessage::class, OutboxMessage::class,
    SyncPosition::class, CachedAccount::class, CachedProfile::class, PendingRead::class], version = 2, exportSchema = false)
abstract class OfflineDatabase : RoomDatabase() {
    abstract fun dao(): OfflineDao

    companion object {
        @Volatile private var instance: OfflineDatabase? = null
        fun get(context: Context): OfflineDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, OfflineDatabase::class.java, "huddle-offline.db")
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(database: SupportSQLiteDatabase) {
                        database.execSQL("CREATE TABLE IF NOT EXISTS CachedProfile (owner TEXT NOT NULL, id TEXT NOT NULL, json TEXT NOT NULL, cachedAt INTEGER NOT NULL, PRIMARY KEY(owner, id))")
                    }
                })
                .build().also { instance = it }
        }
    }
}

class OfflineStore(context: Context) {
    private val db = OfflineDatabase.get(context)
    private val dao = db.dao()
    private val gson = Gson()
    private val preferences = context.getSharedPreferences("offline-owner", Context.MODE_PRIVATE)
    val owner: String? get() = preferences.getString("id", null)

    suspend fun setAccount(user: User) {
        dao.account(CachedAccount(user.id, gson.toJson(user)))
        preferences.edit().putString("id", user.id).commit()
    }

    suspend fun account(): User? = owner?.let { dao.account(it) }?.let { gson.fromJson(it.json, User::class.java) }

    suspend fun profile(id: String): User? = owner?.let { dao.profile(it, id) }?.let { gson.fromJson(it.json, User::class.java) }

    suspend fun saveProfile(user: User) {
        owner?.let { dao.profile(CachedProfile(it, user.id, gson.toJson(user), System.currentTimeMillis())) }
    }

    fun chats(owner: String): Flow<List<Conversation>> = dao.watchChats(owner).map { rows ->
        rows.map { gson.fromJson(it.json, Conversation::class.java) }.sortedByDescending { it.updatedAt }
    }

    fun messages(owner: String, id: String): Flow<List<Message>> =
        combine(dao.watchMessages(owner, id), dao.watchOutbox(owner, id)) { rows, pending ->
            val saved = rows.map { gson.fromJson(it.json, Message::class.java) }
            val local = pending.map {
                Message(it.clientId, id, owner, it.text, it.createdAt, replyTo = it.replyTo,
                    clientId = it.clientId, delivery = if (it.failure == null) "Pending" else "Failed")
            }
            mergeMessages(saved, local)
        }

    suspend fun replaceChats(owner: String, chats: List<Conversation>) = db.withTransaction {
        dao.clearChats(owner)
        dao.chats(chats.map { CachedChat(owner, it.id, gson.toJson(it)) })
        chats.mapNotNull { it.otherUser }.distinctBy { it.id }.forEach { user ->
            dao.profile(CachedProfile(owner, user.id, gson.toJson(user), System.currentTimeMillis()))
        }
        val ids = chats.map { it.id }
        dao.removeMissingMessages(owner, ids)
        dao.removeMissingOutbox(owner, ids)
        dao.removeMissingPositions(owner, ids)
        dao.removeMissingReads(owner, ids)
    }

    suspend fun saveChat(owner: String, chat: Conversation) {
        dao.chats(listOf(CachedChat(owner, chat.id, gson.toJson(chat))))
        chat.otherUser?.let { dao.profile(CachedProfile(owner, it.id, gson.toJson(it), System.currentTimeMillis())) }
    }

    suspend fun saveMessages(owner: String, messages: List<Message>) = db.withTransaction {
        for (message in messages) {
            val previous = dao.message(owner, message.id)?.let { gson.fromJson(it.json, Message::class.java) }
            val latest = if (previous == null) message else mergeMessages(listOf(previous), listOf(message)).first()
            dao.message(CachedMessage(owner, latest.id, latest.conversationId, gson.toJson(latest)))
            message.clientId?.let { dao.removeOutbox(owner, it) }
        }
    }

    suspend fun enqueue(owner: String, id: String, text: String, reply: String?): String {
        val clientId = UUID.randomUUID().toString()
        val time = DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(Instant.now())
        dao.outbox(OutboxMessage(owner, clientId, id, text, reply, time))
        return clientId
    }

    suspend fun pending(owner: String) = dao.pending(owner)
    suspend fun fail(row: OutboxMessage, reason: String) = dao.outbox(row.copy(failure = reason))
    suspend fun remove(owner: String, clientId: String) = dao.removeOutbox(owner, clientId)
    suspend fun retry(owner: String, id: String, conversationId: String, text: String, reply: String?, time: String) =
        dao.outbox(OutboxMessage(owner, id, conversationId, text, reply, time))
    suspend fun position(owner: String, id: String) = dao.position(owner, id)?.syncedAt
    suspend fun position(owner: String, id: String, time: String) = dao.position(SyncPosition(owner, id, time))
    suspend fun queueRead(owner: String, id: String, messageId: String, time: String) = db.withTransaction {
        val previous = dao.read(owner, id)
        if (previous == null || time > previous.createdAt || (time == previous.createdAt && messageId > previous.messageId)) {
            dao.read(PendingRead(owner, id, messageId, time))
        }
    }
    suspend fun reads(owner: String) = dao.reads(owner)
    suspend fun removeRead(row: PendingRead) = dao.removeRead(row.owner, row.conversationId, row.messageId)

    suspend fun clear(owner: String) {
        if (this.owner == owner) preferences.edit().remove("id").commit()
        db.withTransaction {
            dao.clearAccount(owner)
            dao.clearProfiles(owner)
            dao.clearChats(owner)
            dao.clearMessages(owner)
            dao.clearOutbox(owner)
            dao.clearPositions(owner)
            dao.clearReads(owner)
        }
    }
}
