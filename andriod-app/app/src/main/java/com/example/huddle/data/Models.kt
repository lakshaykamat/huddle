package com.example.huddle.data

data class Session(val accessToken: String, val refreshToken: String)
data class User(val id: String, val username: String, val displayName: String, val bio: String?,
    val online: Boolean = false, val lastSeen: String? = null, val avatarPreset: Int? = null)
data class Conversation(val id: String, val otherUser: User?, val updatedAt: String?,
    val unreadCount: Int = 0, val otherReadAt: String? = null, val otherReadId: String? = null,
    val muted: Boolean = false, val archived: Boolean = false, val canSend: Boolean = true, val blockedByMe: Boolean = false)
data class Message(val id: String, val conversationId: String, val senderId: String, val text: String,
    val createdAt: String, val replyTo: String? = null, val editedAt: String? = null, val deletedAt: String? = null,
    val attachment: Attachment? = null, val clientId: String? = null, val delivery: String? = null)
data class Attachment(val name: String, val mimeType: String, val size: Long, val kind: String)
data class DeviceToken(val token: String)
data class MessagePage(val items: List<Message>, val nextCursor: String?)
data class RegisterRequest(val username: String?, val displayName: String, val password: String,
    val email: String? = null, val avatarPreset: Int? = null)
data class LoginRequest(val identifier: String, val password: String)
data class RefreshRequest(val refreshToken: String)
data class CreateConversation(val userId: String)
data class SendMessage(val text: String, val replyTo: String? = null, val clientId: String? = null)
data class SyncPage(val items: List<Message>, val syncedAt: String, val nextCursor: String?)
data class ConversationPreferences(val muted: Boolean? = null, val archived: Boolean? = null)
data class DeleteAccount(val password: String)
data class PrivacyEvent(val userId: String, val otherId: String? = null, val conversationIds: List<String>? = null)
data class EditMessage(val text: String)
data class ReadMessage(val messageId: String)
data class ReadEvent(val conversationId: String, val userId: String, val messageId: String, val createdAt: String)
data class TypingEvent(val conversationId: String, val userId: String, val typing: Boolean)
data class PresenceEvent(val userId: String, val online: Boolean, val lastSeen: String?)
data class UpdateProfile(val displayName: String, val bio: String)

