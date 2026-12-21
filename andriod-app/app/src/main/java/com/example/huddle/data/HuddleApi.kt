package com.example.huddle.data

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.DELETE
import retrofit2.http.Header
import retrofit2.http.HTTP
import retrofit2.http.Multipart
import retrofit2.http.Part
import retrofit2.http.Streaming
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface HuddleApi {
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): Session

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Session

    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): Session

    @POST("auth/logout")
    suspend fun logout(@Body body: RefreshRequest)

    @POST("devices")
    suspend fun registerDevice(@Header("Authorization") auth: String, @Body body: DeviceToken)

    @HTTP(method = "DELETE", path = "devices", hasBody = true)
    suspend fun unregisterDevice(@Header("Authorization") auth: String, @Body body: DeviceToken)

    @GET("users/me")
    suspend fun me(@Header("Authorization") auth: String): User

    @GET("users/{id}")
    suspend fun profile(@Header("Authorization") auth: String, @Path("id") id: String): User

    @PATCH("users/me")
    suspend fun updateProfile(@Header("Authorization") auth: String, @Body body: UpdateProfile): User

    @Multipart
    @POST("users/me/avatar")
    suspend fun uploadAvatar(@Header("Authorization") auth: String, @Part file: MultipartBody.Part): User

    @DELETE("users/me/avatar")
    suspend fun removeAvatar(@Header("Authorization") auth: String): User

    @Streaming
    @GET("users/{id}/avatar")
    suspend fun avatar(@Header("Authorization") auth: String, @Path("id") id: String): ResponseBody

    @GET("users/search")
    suspend fun search(@Header("Authorization") auth: String, @Query("q") query: String): List<User>

    @POST("users/contacts/match")
    suspend fun matchContacts(@Header("Authorization") auth: String, @Body body: MatchContactsRequest): List<User>

    @GET("conversations")
    suspend fun conversations(@Header("Authorization") auth: String): List<Conversation>

    @PATCH("conversations/{id}/preferences")
    suspend fun preferences(@Header("Authorization") auth: String, @Path("id") id: String,
        @Body body: ConversationPreferences): Conversation

    @GET("privacy/blocked")
    suspend fun blocked(@Header("Authorization") auth: String): List<User>

    @POST("privacy/blocked/{id}")
    suspend fun block(@Header("Authorization") auth: String, @Path("id") id: String)

    @DELETE("privacy/blocked/{id}")
    suspend fun unblock(@Header("Authorization") auth: String, @Path("id") id: String)

    @HTTP(method = "DELETE", path = "privacy/account", hasBody = true)
    suspend fun deleteAccount(@Header("Authorization") auth: String, @Body body: DeleteAccount)

    @GET("conversations/{id}/messages/sync")
    suspend fun sync(@Header("Authorization") auth: String, @Path("id") id: String,
        @Query("since") since: String?, @Query("cursor") cursor: String?): SyncPage

    @POST("conversations")
    suspend fun createConversation(@Header("Authorization") auth: String, @Body body: CreateConversation): Conversation

    @GET("conversations/{id}/messages")
    suspend fun messages(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Query("before") before: String? = null,
        @Query("limit") limit: Int = 30,
    ): MessagePage

    @GET("conversations/{id}/messages/search")
    suspend fun searchMessages(@Header("Authorization") auth: String, @Path("id") id: String,
        @Query("query") query: String, @Query("before") before: String?): MessageSearchPage

    @GET("conversations/{id}/messages/{messageId}/context")
    suspend fun messageContext(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String): MessagePage

    @POST("conversations/{id}/messages")
    suspend fun send(@Header("Authorization") auth: String, @Path("id") id: String, @Body body: SendMessage): Message

    @Multipart
    @POST("conversations/{id}/messages/attachment")
    suspend fun upload(@Header("Authorization") auth: String, @Path("id") id: String,
        @Part file: MultipartBody.Part, @Part("text") text: RequestBody?, @Part("replyTo") replyTo: RequestBody?,
        @Part("clientId") clientId: RequestBody?): Message

    @Streaming
    @GET("conversations/{id}/messages/{messageId}/attachment")
    suspend fun download(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String): ResponseBody

    @POST("conversations/{id}/messages/read")
    suspend fun read(@Header("Authorization") auth: String, @Path("id") id: String, @Body body: ReadMessage)

    @POST("conversations/{id}/messages/{messageId}/reactions")
    suspend fun react(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String, @Body body: ToggleReaction): Message

    @POST("conversations/{id}/messages/{messageId}/forward")
    suspend fun forward(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String, @Body body: ForwardMessage): Message

    @PATCH("conversations/{id}/messages/{messageId}")
    suspend fun edit(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String, @Body body: EditMessage): Message

    @DELETE("conversations/{id}/messages/{messageId}")
    suspend fun remove(@Header("Authorization") auth: String, @Path("id") id: String,
        @Path("messageId") messageId: String): Message
}

