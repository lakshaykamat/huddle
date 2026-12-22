package com.example.huddle

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.huddle.data.*
import com.example.huddle.notifications.DeviceRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.core.content.FileProvider
import retrofit2.HttpException
import java.io.IOException
import java.io.File

enum class Screen { RESTORE, AUTH, WELCOME, CHATS, SEARCH, CONTACTS, CHAT, PROFILE, ATTACHMENT, PRIVACY, SETTINGS }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class HuddleState(
    val screen: Screen = Screen.AUTH,
    val user: User? = null,
    val conversations: List<Conversation> = emptyList(),
    val results: List<User> = emptyList(),
    val contactResults: List<User> = emptyList(),
    val conversation: Conversation? = null,
    val messages: List<Message> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = false,
    val sending: Boolean = false,
    val draft: String = "",
    val connected: Boolean = false,
    val error: String? = null,
    val reply: Message? = null,
    val forwardingMessage: Message? = null,
    val messageSearchOpen: Boolean = false,
    val messageSearchQuery: String = "",
    val messageSearchResults: List<Message> = emptyList(),
    val messageSearchNextCursor: String? = null,
    val messageSearchLoading: Boolean = false,
    val messageSearchError: String? = null,
    val highlightQuery: String = "",
    val jumpMessageId: String? = null,
    val editing: Message? = null,
    val typing: Boolean = false,
    val profile: User? = null,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val selectedAttachment: SelectedAttachment? = null,
    val previewMessage: Message? = null,
    val previewFile: File? = null,
    val transferring: Boolean = false,
    val transferProgress: Float = 0f,
    val blockedUsers: List<User> = emptyList(),
    val showArchived: Boolean = false,
    val attachmentClientId: String? = null,
)

class HuddleViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application
    private val repository = Repository.get(application)
    private val offline = OfflineStore(application)
    private val preferences = application.getSharedPreferences("appearance", 0)
    private val theme = ThemeMode.entries.find { it.name == preferences.getString("theme", null) } ?: ThemeMode.SYSTEM
    private val mutableState = MutableStateFlow(
        HuddleState(screen = if (repository.session == null) Screen.AUTH else Screen.RESTORE, theme = theme)
    )
    val state = mutableState.asStateFlow()
    private var foreground = false
    private var navigation: Job? = null
    private var reconnect: Job? = null
    private var refresh: Job? = null
    private var typingTimeout: Job? = null
    private var typingStop: Job? = null
    private var typingConversation: String? = null
    private var lastTypingUpdate = 0L
    private var lastReadSent: String? = null
    private var profileReturn = Screen.CHATS
    private var privacyReturn = Screen.CHATS
    private var pendingConversation: String? = null
    private var transfer: Job? = null
    private var chatObservation: Job? = null
    private var messageObservation: Job? = null
    private var messageSearchJob: Job? = null
    private val realtime = Realtime(
        onConnected = {
            mutableState.update { it.copy(connected = true) }
            state.value.user?.let { SyncWorker.schedule(context, it.id) }
            refreshVisible()
        },
        onDisconnected = { mutableState.update { it.copy(connected = false) } },
        onExpired = { token -> renewSocket(token) },
        onMessage = { message ->
            cacheMessage(message)
            mutableState.update { current ->
                if (current.screen == Screen.CHAT && current.conversation?.id == message.conversationId)
                    current.copy(messages = mergeMessages(current.messages, listOf(message)))
                else current
            }
            markVisibleRead()
            if (state.value.screen == Screen.CHATS) refreshVisible()
        },
        onUpdated = { message ->
            cacheMessage(message)
            mutableState.update { current ->
                if (current.conversation?.id == message.conversationId)
                    current.copy(messages = mergeMessages(current.messages, listOf(message)),
                        reply = current.reply?.let { if (it.id == message.id) message.takeUnless { m -> m.deletedAt != null } else it },
                        editing = current.editing?.let { if (it.id == message.id && message.deletedAt != null) null else it })
                else current
            }
            if (state.value.screen == Screen.CHATS) refreshVisible()
        },
        onRead = { event ->
            mutableState.update { current ->
                if (current.user?.id == event.userId) current
                else {
                    fun update(chat: Conversation): Conversation =
                        if (chat.id == event.conversationId && isAfter(event.createdAt, event.messageId, chat.otherReadAt, chat.otherReadId))
                            chat.copy(otherReadAt = event.createdAt, otherReadId = event.messageId) else chat
                    current.copy(conversation = current.conversation?.let(::update), conversations = current.conversations.map(::update))
                }
            }
            state.value.conversation?.takeIf { it.id == event.conversationId }?.let {
                applyChat(if (state.value.user?.id == event.userId) it.copy(unreadCount = 0) else it)
            }
            if (state.value.screen == Screen.CHATS) refreshVisible()
        },
        onTyping = { event ->
            if (state.value.screen == Screen.CHAT && state.value.conversation?.id == event.conversationId) {
                typingTimeout?.cancel()
                mutableState.update { it.copy(typing = event.typing) }
                if (event.typing) typingTimeout = viewModelScope.launch {
                    delay(5000)
                    mutableState.update { it.copy(typing = false) }
                }
            }
        },
        onPresence = { event ->
            updateUsers { user -> if (user.id == event.userId) user.copy(online = event.online,
                lastSeen = event.lastSeen ?: user.lastSeen) else user }
        },
        onProfile = { user -> updateUsers { if (it.id == user.id) user else it } },
        onPrivacy = { refreshPrivacy() },
        onPreferences = { chat -> applyChat(chat) },
    )

    init {
        if (repository.session == null) {
            offline.owner?.let { owner ->
                SyncWorker.cancel(context, owner)
                viewModelScope.launch { offline.clear(owner) }
            }
        }
    }

    private fun cacheMessage(message: Message) {
        val owner = state.value.user?.id ?: return
        viewModelScope.launch { if (offline.owner == owner) offline.saveMessages(owner, listOf(message)) }
    }

    private fun applyChat(chat: Conversation) {
        val owner = state.value.user?.id ?: return
        viewModelScope.launch { if (offline.owner == owner) offline.saveChat(owner, chat) }
        mutableState.update { it.copy(conversation = if (it.conversation?.id == chat.id) chat else it.conversation) }
    }

    private fun refreshPrivacy() {
        val owner = state.value.user?.id ?: return
        viewModelScope.launch {
            try {
                val chats = repository.conversations()
                if (offline.owner != owner) return@launch
                offline.replaceChats(owner, chats)
                val currentId = state.value.conversation?.id
                if (currentId != null) {
                    val updated = chats.find { it.id == currentId }
                    if (updated == null) backToChats()
                    else mutableState.update { it.copy(conversation = updated) }
                }
            } catch (_: IOException) { } catch (error: Exception) { report(error) }
        }
    }

    private fun observeChats(owner: String) {
        chatObservation?.cancel()
        chatObservation = viewModelScope.launch {
            offline.chats(owner).collect { chats ->
                if (state.value.user?.id == owner) mutableState.update { current ->
                    val chat = current.conversation?.let { open -> chats.find { it.id == open.id } ?: open }
                    current.copy(conversations = chats, conversation = chat)
                }
            }
        }
    }

    private fun observeMessages(owner: String, id: String) {
        messageObservation?.cancel()
        messageObservation = viewModelScope.launch {
            offline.messages(owner, id).collect { messages ->
                if (state.value.conversation?.id == id && state.value.user?.id == owner) {
                    mutableState.update { it.copy(messages = messages) }
                    markVisibleRead()
                }
            }
        }
    }

    private fun updateUsers(update: (User) -> User) {
        mutableState.update { current ->
            fun updateChat(chat: Conversation) = chat.copy(otherUser = chat.otherUser?.let(update))
            current.copy(user = current.user?.let(update), profile = current.profile?.let(update),
                conversation = current.conversation?.let(::updateChat), conversations = current.conversations.map(::updateChat),
                results = current.results.map(update))
        }
        val current = state.value
        (listOfNotNull(current.user, current.profile) + current.conversations.mapNotNull { it.otherUser } +
            current.results + current.contactResults + listOfNotNull(current.conversation?.otherUser))
            .distinctBy { it.id }.forEach { user ->
                viewModelScope.launch { if (offline.owner != null) offline.saveProfile(user) }
        }
    }

    fun setTheme(mode: ThemeMode) {
        preferences.edit().putString("theme", mode.name).apply()
        mutableState.update { it.copy(theme = mode) }
    }

    fun onForeground() {
        foreground = true
        when (state.value.screen) {
            Screen.RESTORE -> restore()
            Screen.AUTH -> Unit
            Screen.WELCOME -> Unit
            else -> {
                repository.session?.let { realtime.connect(it.accessToken) }
                registerDevice()
                state.value.user?.let { SyncWorker.schedule(context, it.id) }
                refreshVisible()
            }
        }
    }

    fun onBackground() {
        foreground = false
        stopTyping()
        typingTimeout?.cancel()
        realtime.close()
        reconnect?.cancel()
        mutableState.update { it.copy(connected = false, typing = false) }
    }

    fun restore() {
        navigation?.cancel()
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                val cached = offline.account()
                if (cached != null) {
                    enterChats(cached)
                    viewModelScope.launch {
                        try {
                            val user = repository.me()
                            offline.setAccount(user)
                            mutableState.update { if (it.user?.id == user.id) it.copy(user = user) else it }
                        } catch (_: IOException) { } catch (error: Exception) { report(error) }
                    }
                    return@launch
                }
                val user = repository.me()
                enterChats(user)
            } catch (_: IOException) {
                if (state.value.user == null) report(IOException())
            } catch (error: Exception) {
                report(error)
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun registerEmail(email: String, password: String, avatarPreset: Int, phoneNumber: String?) {
        if (state.value.loading) return
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                repository.registerEmail(email.trim(), password, avatarPreset, phoneNumber)
                val user = repository.me()
                offline.setAccount(user)
                mutableState.update { HuddleState(screen = Screen.WELCOME, user = user, theme = it.theme) }
                delay(850)
                enterChats(user)
            } catch (error: Exception) {
                report(error)
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun login(email: String, password: String) {
        if (state.value.loading) return
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                repository.login(email.trim(), password)
                val user = repository.me()
                enterChats(user)
            } catch (error: Exception) {
                report(error)
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    private suspend fun enterChats(user: User) {
        offline.setAccount(user)
        mutableState.update { HuddleState(screen = Screen.CHATS, user = user, theme = it.theme) }
        observeChats(user.id)
        SyncWorker.schedule(context, user.id)
        if (foreground) repository.session?.let { realtime.connect(it.accessToken) }
        loadChats()
        registerDevice()
        pendingConversation?.let { openFromNotification(it) }
    }

    fun logout() {
        stopTyping()
        navigation?.cancel()
        refresh?.cancel()
        reconnect?.cancel()
        realtime.close()
        transfer?.cancel()
        clearAttachmentCache()
        chatObservation?.cancel()
        messageObservation?.cancel()
        val owner = state.value.user?.id ?: offline.owner
        if (owner != null) SyncWorker.cancel(context, owner)
        viewModelScope.launch {
            // Local sign-out happens immediately, even if the server is unreachable.
            if (owner != null) offline.clear(owner)
            try { repository.logout(DeviceRegistration.token(context)) } catch (_: Exception) { }
        }
        mutableState.value = HuddleState(theme = state.value.theme)
    }

    fun showSearch() {
        navigation?.cancel()
        refresh?.cancel()
        mutableState.update { it.copy(screen = Screen.SEARCH, results = emptyList(), loading = false, error = null) }
    }

    fun showContacts() {
        navigation?.cancel()
        mutableState.update { it.copy(screen = Screen.CONTACTS, contactResults = emptyList(), loading = false, error = null) }
    }

    fun matchContacts(numbers: List<String>) {
        if (state.value.loading) return
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try { mutableState.update { it.copy(contactResults = repository.matchContacts(numbers.distinct().take(500))) } }
            catch (error: Exception) { report(error) }
            finally { mutableState.update { it.copy(loading = false) } }
        }
    }

    fun search(query: String) {
        if (query.isBlank()) return
        navigate(Screen.SEARCH) {
            val results = repository.search(query.trim())
            mutableState.update { it.copy(results = results) }
        }
    }

    fun startConversation(user: User) {
        navigate(state.value.screen) {
            val conversation = repository.createConversation(user.id)
            state.value.user?.id?.let { offline.saveChat(it, conversation) }
            openChat(conversation)
        }
    }

    fun openChat(conversation: Conversation) {
        stopTyping()
        lastReadSent = null
        navigation?.cancel()
        refresh?.cancel()
        mutableState.update {
            it.copy(screen = Screen.CHAT, conversation = conversation, messages = emptyList(),
                nextCursor = null, loading = true, sending = false, draft = "", error = null,
                reply = null, editing = null, forwardingMessage = null, messageSearchOpen = false,
                messageSearchQuery = "", messageSearchResults = emptyList(), messageSearchNextCursor = null,
                highlightQuery = "",
                jumpMessageId = null, typing = false)
        }
        state.value.user?.let { observeMessages(it.id, conversation.id) }
        navigation = viewModelScope.launch {
            try {
                refreshChat(conversation.id)
            } catch (_: IOException) {
                // The cached conversation remains available offline.
            } catch (error: Exception) {
                report(error)
            } finally {
                if (state.value.conversation?.id == conversation.id)
                    mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun backToChats() {
        stopTyping()
        typingTimeout?.cancel()
        navigation?.cancel()
        refresh?.cancel()
        messageObservation?.cancel()
        mutableState.update {
            it.copy(screen = Screen.CHATS, conversation = null, messages = emptyList(),
                nextCursor = null, loading = false, sending = false, draft = "", error = null,
                reply = null, editing = null, forwardingMessage = null, messageSearchOpen = false,
                messageSearchQuery = "", messageSearchResults = emptyList(), messageSearchNextCursor = null,
                highlightQuery = "",
                jumpMessageId = null, typing = false, profile = null)
        }
        loadChats()
    }

    fun loadChats() {
        navigate(Screen.CHATS) {
            val owner = state.value.user?.id ?: return@navigate
            try {
                val conversations = repository.conversations()
                offline.replaceChats(owner, conversations)
            } catch (_: IOException) { }
        }
    }

    fun retryRefresh() {
        when (state.value.screen) {
            Screen.CHATS -> loadChats()
            Screen.CHAT -> state.value.conversation?.let { conversation ->
                navigate(Screen.CHAT) { refreshChat(conversation.id) }
            }
            else -> Unit
        }
    }

    fun loadOlder() {
        val current = state.value
        val id = current.conversation?.id ?: return
        val cursor = current.nextCursor ?: return
        if (current.loading) return
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                val page = repository.messages(id, cursor)
                state.value.user?.id?.let { offline.saveMessages(it, page.items) }
                mutableState.update {
                    if (it.screen == Screen.CHAT && it.conversation?.id == id)
                        it.copy(messages = mergeMessages(it.messages, page.items), nextCursor = page.nextCursor)
                    else it
                }
            } catch (error: Exception) {
                report(error)
            } finally {
                if (state.value.conversation?.id == id) mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun showMessageSearch() {
        messageSearchJob?.cancel()
        mutableState.update { it.copy(messageSearchOpen = true, messageSearchQuery = "",
            messageSearchResults = emptyList(), messageSearchNextCursor = null,
            messageSearchLoading = false, messageSearchError = null) }
    }

    fun closeMessageSearch() {
        messageSearchJob?.cancel()
        mutableState.update { it.copy(messageSearchOpen = false, messageSearchLoading = false, messageSearchError = null) }
    }

    fun searchMessages(query: String) {
        val id = state.value.conversation?.id ?: return
        messageSearchJob?.cancel()
        mutableState.update { it.copy(messageSearchQuery = query, messageSearchError = null,
            messageSearchResults = emptyList(), messageSearchNextCursor = null,
            messageSearchLoading = query.isNotBlank()) }
        if (query.isBlank()) return
        messageSearchJob = viewModelScope.launch {
            delay(250)
            try {
                val page = repository.searchMessages(id, query.trim())
                mutableState.update { if (it.conversation?.id == id && it.messageSearchQuery == query)
                    it.copy(messageSearchResults = page.items, messageSearchNextCursor = page.nextCursor,
                        messageSearchLoading = false) else it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { if (it.conversation?.id == id && it.messageSearchQuery == query) it.copy(messageSearchError = error.message,
                    messageSearchLoading = false) else it }
            }
        }
    }

    fun loadMoreMessageSearch() {
        val current = state.value
        val conversationId = current.conversation?.id ?: return
        val cursor = current.messageSearchNextCursor ?: return
        val query = current.messageSearchQuery.trim()
        if (current.messageSearchLoading || query.isBlank()) return
        messageSearchJob?.cancel()
        messageSearchJob = viewModelScope.launch {
            mutableState.update { it.copy(messageSearchLoading = true, messageSearchError = null) }
            try {
                val page = repository.searchMessages(conversationId, query, cursor)
                mutableState.update { if (it.conversation?.id == conversationId && it.messageSearchQuery.trim() == query)
                    it.copy(messageSearchResults = it.messageSearchResults + page.items,
                        messageSearchNextCursor = page.nextCursor, messageSearchLoading = false) else it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(messageSearchError = error.message, messageSearchLoading = false) }
            }
        }
    }

    fun jumpToMessage(messageId: String) {
        val id = state.value.conversation?.id ?: return
        messageSearchJob?.cancel()
        viewModelScope.launch {
            mutableState.update { it.copy(messageSearchLoading = true, messageSearchError = null,
                messageSearchOpen = false, highlightQuery = it.messageSearchQuery.trim()) }
            try {
                val page = repository.messageContext(id, messageId)
                state.value.user?.id?.let { offline.saveMessages(it, page.items) }
                mutableState.update { if (it.conversation?.id == id) it.copy(messages = page.items,
                    nextCursor = page.nextCursor, jumpMessageId = messageId, messageSearchLoading = false) else it }
            } catch (error: Exception) {
                mutableState.update { it.copy(messageSearchError = error.message, messageSearchLoading = false,
                    messageSearchOpen = true) }
            }
        }
    }

    fun completeMessageJump() {
        mutableState.update { it.copy(jumpMessageId = null) }
    }

    fun updateDraft(text: String) {
        if (text.length > 4000) return
        mutableState.update { it.copy(draft = text) }
        val id = state.value.conversation?.id ?: return
        if (text.isBlank() || !foreground) {
            stopTyping()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (typingConversation != id || now - lastTypingUpdate >= 3000) {
            if (typingConversation != id) stopTyping()
            realtime.typing(id, true)
            typingConversation = id
            lastTypingUpdate = now
        }
        typingStop?.cancel()
        typingStop = viewModelScope.launch { delay(2000); stopTyping() }
    }

    fun send(text: String) {
        val id = state.value.conversation?.id ?: return
        if (text.isBlank() || state.value.sending) return
        stopTyping()
        val editing = state.value.editing
        val reply = state.value.reply
        if (editing == null) {
            val owner = state.value.user?.id ?: return
            mutableState.update { it.copy(sending = true) }
            viewModelScope.launch {
                try {
                    offline.enqueue(owner, id, text.trim(), reply?.id)
                    mutableState.update { if (it.conversation?.id == id) it.copy(draft = "", reply = null, error = null) else it }
                    SyncWorker.schedule(context, owner)
                } catch (error: Exception) { report(error) }
                finally { mutableState.update { it.copy(sending = false) } }
            }
            return
        }
        viewModelScope.launch {
            mutableState.update { it.copy(sending = true, error = null) }
            try {
                val message = repository.edit(id, editing.id, text.trim())
                state.value.user?.id?.let { offline.saveMessages(it, listOf(message)) }
                mutableState.update {
                    if (it.conversation?.id == id) it.copy(
                        messages = mergeMessages(it.messages, listOf(message)),
                        draft = if (it.draft == text) "" else it.draft,
                        reply = null, editing = null,
                    )
                    else it
                }
            } catch (error: Exception) {
                report(error)
            } finally {
                if (state.value.conversation?.id == id) mutableState.update { it.copy(sending = false) }
            }
        }
    }

    private fun stopTyping() {
        typingStop?.cancel()
        typingStop = null
        typingConversation?.let { realtime.typing(it, false) }
        typingConversation = null
    }

    fun replyTo(message: Message) {
        mutableState.update { it.copy(reply = message, editing = null, draft = if (it.editing != null) "" else it.draft) }
    }

    fun editMessage(message: Message) {
        mutableState.update { it.copy(editing = message, reply = null, draft = message.text) }
    }

    fun cancelAction() {
        stopTyping()
        mutableState.update { it.copy(reply = null, editing = null, draft = if (it.editing != null) "" else it.draft) }
    }

    private fun registerDevice() {
        if (repository.session == null) return
        DeviceRegistration.obtain(context) { token ->
            if (repository.session != null) viewModelScope.launch {
                try { repository.registerDevice(token) } catch (_: Exception) { }
            }
        }
    }

    fun openFromNotification(id: String) {
        pendingConversation = id
        if (state.value.user == null) return
        pendingConversation = null
        viewModelScope.launch {
            try {
                val chat = repository.conversations().find { it.id == id }
                if (chat != null) openChat(chat)
            } catch (error: Exception) { report(error) }
        }
    }

    fun selectAttachment(uri: Uri, mimeType: String? = null) {
        stopTyping()
        try {
            val file = AttachmentTransfer(context).describe(uri, mimeType)
            require(!file.mimeType.startsWith("audio/")) { "Sending audio and voice messages is currently disabled." }
            require(file.size <= AttachmentTransfer.MAX_BYTES) { "File exceeds 25 MB." }
            mutableState.update { it.copy(screen = Screen.ATTACHMENT, selectedAttachment = file,
                previewMessage = null, previewFile = null, error = null,
                attachmentClientId = java.util.UUID.randomUUID().toString()) }
        } catch (error: Exception) { report(error) }
    }

    fun previewAttachment(message: Message) {
        if (message.attachment == null) return
        stopTyping()
        mutableState.update { it.copy(screen = Screen.ATTACHMENT, previewMessage = message, selectedAttachment = null,
            previewFile = null, transferring = true, transferProgress = 0f, error = null) }
        transfer = viewModelScope.launch {
            try {
                val file = repository.download(context, message.conversationId, message) { progress ->
                    mutableState.update { it.copy(transferProgress = progress) }
                }
                mutableState.update { it.copy(previewFile = file) }
            } catch (error: Exception) { report(error) }
            finally { mutableState.update { it.copy(transferring = false) } }
        }
    }

    fun openAttachment(message: Message) {
        val attachment = message.attachment ?: return
        stopTyping()
        transfer?.cancel()
        transfer = viewModelScope.launch {
            try {
                val file = repository.download(context, message.conversationId, message) { }
                val content = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(content, attachment.mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (error: Exception) {
                if (error !is CancellationException) {
                    Toast.makeText(context, "Could not open attachment", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun sendAttachment(caption: String) {
        val current = state.value
        val file = current.selectedAttachment ?: return
        val id = current.conversation?.id ?: return
        if (current.transferring) return
        mutableState.update { it.copy(transferring = true, transferProgress = 0f, error = null) }
        transfer = viewModelScope.launch {
            try {
                val message = repository.upload(context, id, file, caption, current.reply?.id, current.attachmentClientId) { progress ->
                    mutableState.update { it.copy(transferProgress = progress) }
                }
                cleanSelection(file)
                state.value.user?.id?.let { offline.saveMessages(it, listOf(message)) }
                mutableState.update { it.copy(screen = Screen.CHAT, selectedAttachment = null, transferring = false,
                    reply = null, messages = mergeMessages(it.messages, listOf(message))) }
                markVisibleRead()
            } catch (error: Exception) { report(error) }
            finally { mutableState.update { it.copy(transferring = false) } }
        }
    }

    fun closeAttachment() {
        if (state.value.transferring) return
        state.value.selectedAttachment?.let(::cleanSelection)
        mutableState.update { it.copy(screen = Screen.CHAT, selectedAttachment = null, previewMessage = null,
            previewFile = null, error = null) }
        refreshVisible()
    }

    private fun cleanSelection(file: SelectedAttachment) {
        if (file.uri.scheme == "file") {
            val selected = file.uri.path?.let(::File) ?: return
            if (selected.parentFile == File(context.cacheDir, "recordings")) selected.delete()
        }
    }

    fun deleteMessage(message: Message) {
        viewModelScope.launch {
            try {
                val updated = repository.remove(message.conversationId, message.id)
                state.value.user?.id?.let { offline.saveMessages(it, listOf(updated)) }
                mutableState.update { it.copy(messages = mergeMessages(it.messages, listOf(updated))) }
                if (state.value.editing?.id == message.id || state.value.reply?.id == message.id) cancelAction()
            } catch (error: Exception) { report(error) }
        }
    }

    fun react(message: Message, emoji: String) {
        viewModelScope.launch {
            try {
                val updated = repository.react(message.conversationId, message.id, emoji)
                state.value.user?.id?.let { offline.saveMessages(it, listOf(updated)) }
                mutableState.update { it.copy(messages = mergeMessages(it.messages, listOf(updated))) }
            } catch (error: Exception) { report(error) }
        }
    }

    fun beginForward(message: Message) {
        mutableState.update { it.copy(forwardingMessage = message) }
    }

    fun cancelForward() {
        mutableState.update { it.copy(forwardingMessage = null) }
    }

    fun forwardTo(conversation: Conversation) {
        val message = state.value.forwardingMessage ?: return
        viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                val forwarded = repository.forward(message.conversationId, message.id, conversation.id)
                state.value.user?.id?.let { offline.saveMessages(it, listOf(forwarded)) }
                mutableState.update { it.copy(forwardingMessage = null) }
                openChat(conversation)
            } catch (error: Exception) {
                report(error)
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun showProfile(id: String) {
        stopTyping()
        profileReturn = state.value.screen
        mutableState.update { it.copy(screen = Screen.PROFILE, profile = null, typing = false, error = null) }
        navigate(Screen.PROFILE) {
            val cached = offline.profile(id)
            if (cached != null) mutableState.update { if (it.screen == Screen.PROFILE) it.copy(profile = cached) else it }
            try {
                val profile = repository.profile(id)
                offline.saveProfile(profile)
                mutableState.update { if (it.screen == Screen.PROFILE) it.copy(profile = profile) else it }
            } catch (error: IOException) {
                if (cached == null) throw error
            }
        }
    }

    fun closeProfile() {
        navigation?.cancel()
        mutableState.update { it.copy(screen = profileReturn, profile = null, loading = false, error = null) }
        if (profileReturn == Screen.CHAT) refreshVisible()
        if (profileReturn == Screen.CHATS) loadChats()
    }

    fun saveProfile(username: String, name: String, bio: String, avatarPreset: Int?, phoneNumber: String?) {
        if (state.value.loading) return
        navigate(Screen.PROFILE) {
            val user = repository.updateProfile(username.trim(), name.trim(), bio.trim(), avatarPreset, phoneNumber)
            updateUsers { if (it.id == user.id) user else it }
            mutableState.update { if (it.screen == Screen.PROFILE) it.copy(profile = user) else it }
        }
    }

    fun uploadAvatar(uri: Uri) {
        if (state.value.loading) return
        navigate(Screen.PROFILE) {
            mutableState.update { it.copy(transferring = true, transferProgress = 0f) }
            try {
                val user = repository.uploadAvatar(context, uri) { progress ->
                    mutableState.update { it.copy(transferProgress = progress) }
                }
                updateUsers { if (it.id == user.id) user else it }
                mutableState.update { if (it.screen == Screen.PROFILE) it.copy(profile = user) else it }
            } finally {
                mutableState.update { it.copy(transferring = false, transferProgress = 0f) }
            }
        }
    }

    fun removeAvatar() {
        if (state.value.loading) return
        navigate(Screen.PROFILE) {
            val user = repository.removeAvatar()
            updateUsers { if (it.id == user.id) user else it }
            mutableState.update { if (it.screen == Screen.PROFILE) it.copy(profile = user) else it }
        }
    }

    fun toggleArchived() {
        mutableState.update { it.copy(showArchived = !it.showArchived) }
    }

    fun setPreferences(muteForMinutes: Int? = null, archived: Boolean? = null) {
        val chat = state.value.conversation ?: return
        viewModelScope.launch {
            try {
                applyChat(repository.preferences(chat.id, muteForMinutes, archived))
            } catch (error: Exception) { report(error) }
        }
    }

    fun showPrivacy() {
        privacyReturn = state.value.screen
        mutableState.update { it.copy(screen = Screen.PRIVACY, blockedUsers = emptyList(), error = null) }
        navigate(Screen.PRIVACY) {
            val blocked = repository.blocked()
            mutableState.update { it.copy(blockedUsers = blocked) }
        }
    }

    fun closePrivacy() {
        navigation?.cancel()
        val destination = privacyReturn
        mutableState.update { it.copy(screen = destination, loading = false, error = null) }
        if (destination == Screen.CHATS) loadChats()
    }

    fun showChats() {
        navigation?.cancel()
        mutableState.update { it.copy(screen = Screen.CHATS, profile = null, conversation = null, loading = false, error = null) }
        loadChats()
    }

    fun showSettings() {
        navigation?.cancel()
        mutableState.update { it.copy(screen = Screen.SETTINGS, conversation = null, loading = false, error = null) }
    }

    fun setBlocked(user: User, blocked: Boolean) {
        navigate(state.value.screen) {
            if (blocked) repository.block(user.id) else repository.unblock(user.id)
            if (state.value.screen == Screen.PRIVACY) {
                val users = repository.blocked()
                mutableState.update { it.copy(blockedUsers = users) }
            } else if (state.value.screen == Screen.PROFILE) {
                closeProfile()
            }
            refreshPrivacy()
        }
    }

    fun deleteAccount(password: String) {
        if (password.isBlank()) return
        navigate(Screen.PROFILE) {
            repository.deleteAccount(password)
            val owner = state.value.user?.id
            realtime.close()
            transfer?.cancel()
            clearAttachmentCache()
            chatObservation?.cancel()
            messageObservation?.cancel()
            if (owner != null) {
                SyncWorker.cancel(context, owner)
                offline.clear(owner)
            }
            repository.clear()
            mutableState.value = HuddleState(theme = state.value.theme)
        }
    }

    private fun clearAttachmentCache() {
        File(context.cacheDir, "attachments").deleteRecursively()
        File(context.cacheDir, "recordings").deleteRecursively()
    }

    fun retryMessage(message: Message) {
        val owner = state.value.user?.id ?: return
        val clientId = message.clientId ?: return
        viewModelScope.launch {
            offline.retry(owner, clientId, message.conversationId, message.text, message.replyTo, message.createdAt)
            SyncWorker.schedule(context, owner)
        }
    }

    fun discardMessage(message: Message) {
        val owner = state.value.user?.id ?: return
        val clientId = message.clientId ?: return
        viewModelScope.launch { offline.remove(owner, clientId) }
    }

    private fun markVisibleRead() {
        val current = state.value
        if (!foreground || current.screen != Screen.CHAT) return
        val chat = current.conversation ?: return
        val message = current.messages.firstOrNull { it.senderId != current.user?.id } ?: return
        if (lastReadSent == message.id) return
        lastReadSent = message.id
        viewModelScope.launch {
            try {
                val owner = current.user?.id ?: return@launch
                offline.queueRead(owner, chat.id, message.id, message.createdAt)
                offline.saveChat(owner, chat.copy(unreadCount = 0))
                SyncWorker.schedule(context, owner)
            }
            catch (error: Exception) {
                if (lastReadSent == message.id) lastReadSent = null
                report(error)
            }
        }
    }

    private fun refreshVisible() {
        refresh?.cancel()
        val current = state.value
        if (current.screen != Screen.CHATS && current.screen != Screen.CHAT) return
        refresh = viewModelScope.launch {
            try {
                if (current.screen == Screen.CHATS) {
                    val chats = repository.conversations()
                    current.user?.id?.let { if (offline.owner == it) offline.replaceChats(it, chats) }
                } else current.conversation?.let { refreshChat(it.id) }
            } catch (_: IOException) {
                // Cached data is available until the connection returns.
            } catch (error: Exception) {
                report(error)
            }
        }
    }

    private suspend fun refreshChat(id: String) {
        val owner = state.value.user?.id ?: return
        val page = repository.messages(id)
        if (offline.owner != owner) return
        offline.saveMessages(owner, page.items)
        mutableState.update {
            if (it.screen == Screen.CHAT && it.conversation?.id == id) {
                it.copy(nextCursor = page.nextCursor)
            } else it
        }
        val chat = repository.conversations().find { it.id == id }
        if (chat != null) {
            offline.saveChat(owner, chat)
            mutableState.update { if (it.screen == Screen.CHAT && it.conversation?.id == id) it.copy(conversation = chat) else it }
        }
        markVisibleRead()
    }

    private fun renewSocket(token: String) {
        reconnect?.cancel()
        reconnect = viewModelScope.launch {
            while (foreground && repository.session != null) {
                try {
                    val updated = repository.refreshToken(token)
                    if (foreground) realtime.connect(updated)
                    return@launch
                } catch (error: CancellationException) {
                    throw error
                } catch (error: SessionExpired) {
                    report(error)
                    return@launch
                } catch (_: Exception) {
                    delay(5000)
                }
            }
        }
    }

    private fun navigate(screen: Screen, block: suspend () -> Unit) {
        navigation?.cancel()
        navigation = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                block()
            } catch (error: Exception) {
                report(error)
            } finally {
                if (state.value.screen == screen) mutableState.update { it.copy(loading = false) }
            }
        }
    }

    private fun report(error: Exception) {
        if (error is CancellationException) throw error
        if (error is SessionExpired) {
            realtime.close()
            val owner = offline.owner
            if (owner != null) {
                SyncWorker.cancel(context, owner)
                viewModelScope.launch { offline.clear(owner) }
            }
            chatObservation?.cancel()
            messageObservation?.cancel()
            mutableState.value = HuddleState(error = error.message, theme = state.value.theme)
            return
        }
        val message = when (error) {
            is IOException -> "Cannot reach the server. Check your connection and try again."
            is HttpException -> when (error.code()) {
                401 -> "Invalid credentials or expired session."
                403 -> "You do not have access."
                409 -> "That username, email address, or phone number is already in use."
                400 -> "Check the information and try again."
                429 -> "Too many attempts. Try again later."
                else -> "Server error (${error.code()}). Try again."
            }
            else -> error.message ?: "Something went wrong. Try again."
        }
        mutableState.update { it.copy(error = message) }
    }

    fun dismissError() { mutableState.update { it.copy(error = null) } }

    override fun onCleared() {
        realtime.close()
        super.onCleared()
    }
}

internal fun mergeMessages(first: List<Message>, second: List<Message>): List<Message> =
    (first + second).groupBy { it.id }.values.map { versions ->
        versions.maxWithOrNull(compareBy<Message> { it.deletedAt != null }.thenBy { it.editedAt ?: it.createdAt })!!
    }
        .sortedWith(compareByDescending<Message> { it.createdAt }.thenByDescending { it.id })

internal fun isAfter(time: String, id: String, previousTime: String?, previousId: String?): Boolean =
    previousTime == null || time > previousTime || (time == previousTime && id > (previousId ?: ""))

