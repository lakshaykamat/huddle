# Huddle server

A NestJS and MongoDB server for one-to-one text messaging. Socket.IO delivers new messages to connected participants. MongoDB stores the history.

## Local setup

Install Node.js 22 or newer and Docker with Compose.

~~~sh
npm ci
npm run db:up
~~~

Copy `.env.example` to `.env` and replace `JWT_SECRET` with a random secret of at least 32 characters. Generate one with:

~~~sh
node -e "console.log(require('node:crypto').randomBytes(32).toString('hex'))"
~~~

Then start the server.

~~~sh
npm run start:dev
~~~

[Health check](http://localhost:3000/health) returns `{"status":"ok","database":"connected"}` when MongoDB is available. Environment variables override the file. The default port is 3000 and the default database is `mongodb://127.0.0.1:27017/huddle`.

## Commands

| Command | Purpose |
| --- | --- |
| `npm run db:up` | Start MongoDB and wait for readiness |
| `npm run db:down` | Stop MongoDB while retaining its volume |
| `npm run start:dev` | Run with file watching |
| `npm run build` | Compile to `dist` |
| `npm start` | Run the compiled server |
| `npm test` | Build and run foundation tests |
| `npm run test:integration` | Build and test the HTTP and socket flows against MongoDB |

Integration tests create and remove a uniquely named test database. Set `TEST_MONGODB_URI` to change the MongoDB host. The tests restart the server and verify persisted history.

## HTTP API

Send JSON bodies with `Content-Type: application/json`. Protected endpoints require `Authorization: Bearer <accessToken>`.

| Method | Path | Body or query |
| --- | --- | --- |
| POST | `/auth/register` | `{"username":"alice","displayName":"Alice","password":"password123","email":"alice@example.com","bio":"Hello"}` |
| POST | `/auth/login` | `{"identifier":"alice","password":"password123"}` |
| POST | `/auth/refresh` | `{"refreshToken":"..."}` |
| POST | `/auth/logout` | `{"refreshToken":"..."}` |
| GET | `/users/me` | Current public profile |
| PATCH | `/users/me` | Optional `displayName` and `bio` |
| GET | `/users/:id` | Public profile and presence |
| GET | `/users/search?q=ali` | Username prefix, up to 20 results |
| POST | `/conversations` | `{"userId":"..."}` |
| GET | `/conversations` | Current user's conversations |
| POST | `/conversations/:id/messages` | `{"text":"Hello","replyTo":"optional message ID"}` |
| GET | `/conversations/:id/messages` | Optional `limit` (1–100) and `before` cursor |
| POST | `/conversations/:id/messages/read` | `{"messageId":"..."}` |
| PATCH | `/conversations/:id/messages/:messageId` | `{"text":"Updated"}` |
| DELETE | `/conversations/:id/messages/:messageId` | No body |

Registration accepts optional email and bio. Usernames are case-insensitive and contain 3–30 letters, digits, or underscores. Login accepts a username or email. Registration, login, and refresh return `accessToken` and `refreshToken`. Refresh rotates the token. Logout revokes the supplied refresh token. Existing access tokens remain valid until their 15-minute expiry. Refresh tokens expire after 30 days.

Conversation creation returns the existing conversation for the same pair when one exists. Messages contain `id`, `conversationId`, `senderId`, `text`, and `createdAt`. History returns `{"items":[...],"nextCursor":"..."}` newest first. Pass `nextCursor` as `before` to load older messages. A null cursor marks the end.

Conversation responses include `unreadCount`, `otherReadAt` and `otherReadId`. Read cursors advance through the specified message and never move backward. Only the sender can edit or delete a message. Deleted messages remain in history as tombstones with empty text and a `deletedAt` timestamp. Edits include `editedAt`.

## Socket.IO

Connect to the default namespace with `auth: { token: accessToken }`. Invalid tokens are rejected. Connections close when the access token expires. Refresh and reconnect with the new access token.

Emit `message:send` with `{"conversationId":"...","text":"Hello"}` and an acknowledgement callback. Success returns `{"ok":true,"message":{...}}`. Failure returns `{"ok":false,"status":403}` or another HTTP-style status.

Both participants receive `message:new` with the persisted message for sends through HTTP or Socket.IO. Fetch history after reconnecting to recover missed events.

Both participants also receive `message:updated` and `conversation:read`. The read event includes `conversationId`, `userId`, `messageId` and `createdAt`. Emit `conversation:typing` with `conversationId` and a boolean `typing` to notify the other participant. Presence changes arrive as `user:presence` with `userId`, `online` and `lastSeen`. Profile changes arrive as `user:updated`. Presence tracks connections in the single server process and persists the last disconnect time.

## Security and deployment

Passwords use salted scrypt hashes. Refresh tokens are random and stored as hashes. Conversation membership is checked for every message send and history request. Authentication routes have a basic in-memory rate limit.

Use HTTPS/WSS, a strong private JWT secret, and a secured MongoDB instance in deployment. The Compose database is for local development. The server uses one process and an in-memory Socket.IO adapter.

## Attachments and notifications

Attachments are stored on the server filesystem under `ATTACHMENT_DIR` (default `attachment-data` relative to the working directory). Mount and back up this directory alongside MongoDB in deployment. Do not expose it as a static directory. Each message supports one file up to 25 MB. Supported formats include JPEG, PNG, GIF, WebP, MP4, WebM, PDF, UTF-8 text, DOCX, XLSX, PPTX, M4A, Ogg and MP3.

Upload with multipart form data to `POST /conversations/:id/messages/attachment` using the `file` field and optional `text` and `replyTo` fields. Download with an authenticated request to `GET /conversations/:id/messages/:messageId/attachment`. Both routes require conversation membership.

For push delivery, enable the Firebase Cloud Messaging API in your Firebase project. Set `FCM_ENABLED=true`, `FCM_PROJECT_ID` to the project ID, and `GOOGLE_APPLICATION_CREDENTIALS` to the absolute path of a service account JSON file with permission to send FCM messages. Keep that file outside the repository. Application Default Credentials can also be supplied by the hosting environment. The app registers tokens through `POST /devices` and removes them through `DELETE /devices`, both with a JSON `token` field. Notifications contain the conversation and message IDs and a generic message preview.

## Offline sync and privacy

Text and attachment sends accept an optional UUID `clientId`. Reusing it for the same sender and conversation returns the original message. The unique index prevents concurrent retries from inserting duplicates.

Use `GET /conversations/:id/messages/sync` with an optional ISO `since` timestamp and the returned `nextCursor` for subsequent pages. Each response includes `syncedAt`. Save the first page's timestamp after all pages have been applied. The server overlaps the timestamp by five seconds to accommodate concurrent changes. Results include edits and deletion tombstones.

Use `PATCH /conversations/:id/preferences` with `muted` or `archived` booleans for the current user. Muting suppresses push notifications. Archiving changes the user's chat list. Blocking through `POST /privacy/blocked/:id` prevents new messages, edits, typing and read receipts in either direction. Existing history remains available. Use `GET /privacy/blocked` and `DELETE /privacy/blocked/:id` to list and remove blocks.

`DELETE /privacy/account` accepts a JSON `password` and permanently removes the account, its conversations and their messages and attachments for both participants. This also revokes refresh tokens and removes device registrations.
