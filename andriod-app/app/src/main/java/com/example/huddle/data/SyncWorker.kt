package com.example.huddle.data

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val owner = inputData.getString("owner") ?: return Result.success()
        val store = OfflineStore(applicationContext)
        val repository = Repository.get(applicationContext)
        if (store.owner != owner || repository.session == null) return Result.success()
        try {
            val chats = repository.conversations()
            if (store.owner != owner) return Result.success()
            store.replaceChats(owner, chats)
            for (row in store.pending(owner)) {
                if (store.owner != owner) return Result.success()
                try {
                    val sent = repository.send(row.conversationId, row.text, row.replyTo, row.clientId)
                    if (store.owner == owner) store.saveMessages(owner, listOf(sent))
                } catch (error: HttpException) {
                    if (error.code() in 400..499 && error.code() != 429 && error.code() != 401) {
                        store.fail(row, "Server rejected this message (${error.code()})")
                    } else throw error
                }
            }
            val reads = store.reads(owner)
            for (read in reads) {
                if (store.owner != owner) return Result.success()
                try {
                    repository.read(read.conversationId, read.messageId)
                } catch (error: HttpException) {
                    if (error.code() !in 400..499 || error.code() == 429 || error.code() == 401) throw error
                }
                store.removeRead(read)
            }
            if (reads.isNotEmpty()) store.replaceChats(owner, repository.conversations())
            for (chat in chats) {
                if (store.owner != owner) return Result.success()
                val since = store.position(owner, chat.id)
                var cursor: String? = null
                var watermark: String? = null
                do {
                    val page = repository.sync(chat.id, since, cursor)
                    if (store.owner != owner) return Result.success()
                    if (watermark == null) watermark = page.syncedAt
                    store.saveMessages(owner, page.items)
                    cursor = page.nextCursor
                } while (cursor != null)
                watermark?.let { store.position(owner, chat.id, it) }
            }
            return Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: SessionExpired) {
            return Result.failure()
        } catch (_: IOException) {
            return Result.retry()
        } catch (error: HttpException) {
            return if (error.code() == 429 || error.code() >= 500) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context, owner: String) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setInputData(workDataOf("owner" to owner))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("huddle-sync-$owner", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun cancel(context: Context, owner: String) {
            WorkManager.getInstance(context).cancelUniqueWork("huddle-sync-$owner")
        }
    }
}
