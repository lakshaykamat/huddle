# Huddle development plan

## Goal

Build a usable one-to-one messenger with a NestJS server and a native Android app. Ship the smallest complete version first, then add richer messaging features in later phases. Group chats, calls, web and desktop apps, and end-to-end encryption are outside this plan.

## Initial stack

- **Server:** NestJS, TypeScript, MongoDB, Mongoose, Socket.IO.
- **Android:** Kotlin, Jetpack Compose, Material 3, Retrofit/OkHttp. Add Room when offline storage is needed.
- **Authentication:** Email or username and password, with access and refresh tokens.
- **Deployment:** One server process and one MongoDB database. Use HTTPS in deployed environments.

Keep the server as one application. Use simple feature folders (`auth`, `users`, `conversations`, `messages`) and add others only when their features are built. Avoid generic frameworks, microservices, and a database schema for future group chats.

## Where the logic lives

- **Server owns business rules and data:** authentication, who may access a conversation, who may send/edit/delete a message, message persistence and ordering, unread/read state, blocking, attachment permissions, and notification decisions. It validates every request and socket event.
- **Android owns the user experience:** screens, input, local display state, device permissions, file picking, notifications, and later offline caching and retry. It sends user actions to the server and displays the server's result; it does not decide whether an action is allowed or treat local data as authoritative.
- **Work sequence:** Build and verify the core server in Phases 0–1. Build the Android MVP against those working endpoints in Phase 2. In later phases, server and Android tasks can proceed in parallel once each feature's request, response, and socket events are agreed. The server behavior is completed and checked before the matching Android feature is considered done. This keeps progress moving without moving business logic into the app.

## Phase 0 — Server foundation

**Server**
- Create the NestJS project, environment configuration, MongoDB connection, and initial Mongoose models.
- Add a health endpoint and a simple way to start the server and database locally.

**Done when:** The server starts locally, connects to MongoDB, and responds to the health endpoint.

## Phase 1 — Server messaging MVP

**Server**
- Register, log in, refresh a session, and log out.
- Store a unique username and basic profile (display name and optional bio).
- Search users by username.
- Create or find a one-to-one conversation, list a user's conversations, and load messages in pages.
- Send and persist text messages. Use Socket.IO to deliver new messages while both users are online.
- Check authentication and conversation membership on every protected request and socket event.

**Done when:** Two test accounts can register, find each other, create a conversation, exchange messages through the API and Socket.IO, and load chat history after a server restart. Verify these flows with API and socket tests before starting Android.

## Phase 2 — Android messaging MVP

**Android**
- Create the Compose project with a Material 3 theme, navigation, and an API client.
- Configure separate local and deployed server URLs.
- Build login, registration, chat list, user search, and conversation screens.
- Start a conversation, send text, show message timestamps, and load older messages.
- Reconnect the socket and refresh the conversation from the server when the app returns to the foreground.
- Show loading, empty, and error states for the main flows.

**Done when:** Two Android devices can create accounts, find each other, exchange messages in real time, and see the same chat history after restarting the app or server.

## Phase 3 — Everyday messaging

**Server**
- Add read state and unread counts.
- Add message replies, editing, and deletion with simple rules (for example, only the sender may edit or delete their message).
- Add typing events and basic online/last-seen status.

**Android**
- Show unread counts and read state; support reply, edit, delete, copy, and share text.
- Show typing and presence where available.
- Add profile viewing and editing, plus light, dark, and system themes.

**Done when:** The chat list and conversation screen stay consistent across two devices during these actions.

## Phase 4 — Attachments and notifications

**Server**
- Add image, video, document, and voice-note attachments using one storage provider.
- Enforce file size/type limits and restrict downloads to conversation members.
- Register Android device tokens and send Firebase Cloud Messaging notifications for new messages.

**Android**
- Pick, upload, preview, download, and open supported attachments; record and play voice notes.
- Show transfer progress and open the correct conversation from a notification.

**Done when:** Users can exchange supported files and receive a notification while the app is in the background.

## Phase 5 — Offline reliability and privacy

**Server**
- Accept a client-generated message ID so retries cannot create duplicate messages.
- Provide a way to fetch messages missed since the last sync.
- Add blocking, conversation mute/archive, and account deletion.

**Android**
- Use Room to cache chats and messages and queue messages written while offline.
- Retry queued messages after reconnecting and reconcile pending, sent, and read states.
- Add mute, archive, blocked users, and account deletion screens.

**Done when:** A message written offline is sent once after reconnection, missed messages appear, and privacy actions are enforced by the server.

## Phase 6 — Release

- Test registration, messaging, authorization, attachments, notifications, and offline recovery on real devices.
- Deploy the server with HTTPS, database backups, and basic error logging.
- Build and sign an Android release package.
- Fix release-blocking issues before sharing the app.

## Keep the data model small

Start Phase 1 with four collections: **users**, **refresh tokens**, **conversations**, and **messages**. A conversation stores two user IDs; a message stores its conversation ID and sender ID. Add fields or collections only when a phase needs them: read state in Phase 3, attachments and device tokens in Phase 4, and blocking/preferences in Phase 5. Add only the indexes needed for unique usernames, one conversation per user pair, and loading messages by conversation and time.

## Build order and guardrails

1. Finish and verify the server MVP first. Start Android in Phase 2, using the working server API and socket events.
2. Keep the server as the source of truth for messages and permissions. Socket events update the UI; API pagination and sync recover anything missed.
3. Add only the tests needed to protect important behavior: authentication, conversation access, message delivery, and retry deduplication.
4. Use HTTPS/WSS, secure Android token storage, password hashing, and basic login rate limits from the first usable release.
