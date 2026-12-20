package com.example.huddle

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.Lifecycle
import com.example.huddle.data.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class MessagingFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun registerFindSendAndReceive() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Requires a running local server", args.getString("huddleLive") == "true")
        val suffix = System.currentTimeMillis().toString()
        val alice = "alice" + suffix
        val bob = "bob" + suffix
        val api = Retrofit.Builder().baseUrl(BuildConfig.BASE_URL)
            .client(OkHttpClient())
            .addConverterFactory(GsonConverterFactory.create()).build().create(HuddleApi::class.java)
        val bobSession = runBlocking {
            api.register(RegisterRequest(bob, "Bob", "password123"))
        }

        // Sign out any session left by a previous manual run.
        if (compose.onAllNodesWithText("Search people...").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText("Sign out").performClick()
        }
        compose.onNodeWithText("Create an account").performClick()
        compose.onNodeWithText("Email").performTextInput("${alice}@example.com")
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Password").performTextInput("password123")
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Display name").performTextInput("Alice")
        compose.onNodeWithText("Create account").performClick()
        waitFor("Search people...")
        compose.onNodeWithText("Search people...").performClick()
        compose.onNodeWithText("Username").performTextInput(bob)
        compose.onNodeWithText("Search").performClick()
        waitFor("@" + bob)
        compose.onNodeWithText("@" + bob).performClick()
        waitFor("Message")
        compose.onNodeWithText("Message").performTextInput("Hello Bob")
        compose.onNodeWithContentDescription("Send").performClick()
        waitFor("Hello Bob")

        val conversations = runBlocking { api.conversations("Bearer " + bobSession.accessToken) }
        val conversation = conversations.single { it.otherUser?.username == alice }
        val history = runBlocking { api.messages("Bearer " + bobSession.accessToken, conversation.id) }
        assertEquals("Hello Bob", history.items.first().text)
        runBlocking { api.send("Bearer " + bobSession.accessToken, conversation.id, SendMessage("Hello Alice")) }
        waitFor("Hello Alice")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        runBlocking { api.send("Bearer " + bobSession.accessToken, conversation.id, SendMessage("While away")) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("While away")
    }

    private fun waitFor(text: String) {
        compose.waitUntil(timeoutMillis = 20000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}

