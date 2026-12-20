# Huddle Android

A Kotlin and Jetpack Compose app for registration, sign-in, user search, chat history, and real-time text messaging.

## Build

Install Android Studio, Android SDK Platform 37, and a compatible JDK (17 or newer). Open this directory in Android Studio and sync Gradle. The project uses the Gradle wrapper.

~~~powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
~~~

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Android Gradle Plugin 9.0.1 may warn that Platform 37 is newer than its tested SDK range.

## Connect to the server

Start MongoDB and the server using the [server instructions](../server/README.md).

The debug build uses `http://127.0.0.1:3000/` from `gradle.properties`. Forward the port for each connected device or emulator.

~~~powershell
adb reverse tcp:3000 tcp:3000
.\gradlew.bat :app:installDebug "-PhuddleLocalUrl=http://127.0.0.1:3000/"
~~~

When multiple devices are connected, select each with `adb -s <device-id> reverse tcp:3000 tcp:3000`. Repeat forwarding after reconnecting a device.

For a device on the same network, set `huddleLocalUrl` to the host's reachable address and ensure the firewall allows the port. URLs must end in a slash. Debug builds allow HTTP for local development.

For a deployed server, provide an HTTPS URL when building release:

~~~powershell
.\gradlew.bat :app:assembleRelease "-PhuddleDeployedUrl=https://your-server.example/"
~~~

The release URL defaults to a non-routable placeholder until configured. Release builds disallow cleartext traffic. Configure release signing separately for distribution.

## Verification

Unit tests cover message merging and timestamp formatting. The opt-in device test exercises registration, search, sending, receiving, and foreground recovery against a running server. Use a disposable database for test accounts and forward the server port first.

~~~powershell
adb reverse tcp:3000 tcp:3000
.\gradlew.bat :app:connectedDebugAndroidTest "-PhuddleLocalUrl=http://127.0.0.1:3000/" "-Pandroid.testInstrumentationRunnerArguments.huddleLive=true"
~~~

Without `huddleLive=true`, the live test is skipped. The test creates two accounts on the configured server.

## Structure

- `data/` contains the Retrofit API, models, encrypted session storage, and Socket.IO connection.
- `HuddleViewModel.kt` manages navigation, session lifecycle, history, and screen state.
- `ui/` contains the Compose screens and Material 3 theme.

Tokens are encrypted with an Android Keystore key. Room stores account-scoped chats, messages, pending text messages and read cursors. WorkManager retries pending messages when connectivity returns and syncs changes from the server. Signing out clears the local account cache. Attachments, edits and privacy changes require a connection.

Use the chat menu to mute or archive a conversation. The chat list menu opens archived chats and blocked users. Open a participant's profile to block them. Account deletion is available from your own profile and requires your password.

Tap a message to reply, copy or share its text. Your own messages also offer edit and delete. Open a profile from the chat list or conversation header. Your profile includes display name, bio and theme settings. Read receipts, unread counts, typing and presence update through the server connection.

## Attachments and Firebase

Use **Attach file** to pick and preview a supported file, or **Voice note** to record audio. Tap an attachment message and choose **Open attachment** to download and preview it. The preview can save the file to Downloads. The server enforces the 25 MB limit and supported formats.

To enable notifications, register an Android app with package name `com.example.huddle` in the same Firebase project used by the server. Add the following values from its Firebase configuration to your user Gradle properties file (`~/.gradle/gradle.properties`) and rebuild.

~~~properties
huddleFirebaseProjectId=your-project-id
huddleFirebaseAppId=your-android-app-id
huddleFirebaseApiKey=your-api-key
huddleFirebaseSenderId=your-project-number
~~~

Use a device with Google Play services and grant notification permission on Android 13 or newer. Without these values, messaging and attachments remain available and push registration is disabled. See the [server setup](../server/README.md#attachments-and-notifications) for server credentials.

