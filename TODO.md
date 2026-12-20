# Huddle TODO

## Store attachments in MongoDB GridFS

- [ ] Replace filesystem attachment storage with a GridFS bucket using the existing MongoDB connection.
- [ ] Stream uploads and downloads through GridFS while preserving the 25 MB limit, file validation, and conversation membership checks.
- [ ] Store the GridFS file ID and required metadata with each attachment.
- [ ] Update message and account deletion to remove associated GridFS files. Clean up uploads if message creation fails.
- [ ] Plan and test migration of existing filesystem attachments before removing the old files.
- [ ] Test uploads, downloads, authorization, deletion, and retrieval after a server restart.
- [ ] Update setup and backup documentation for GridFS.

## Email and password accounts

- [ ] Start registration with email and password, then collect the name and optional PFP in the onboarding journey below.
- [ ] Require and normalize email for new accounts, enforce uniqueness, and retain password hashing.
- [ ] Simplify login to email and password only.
- [ ] Decide how existing accounts without an email will migrate and preserve access for existing users.
- [ ] Test registration, duplicate emails, invalid credentials, login, and session refresh.

## Guided account and login journey

- [ ] Design a welcoming, Telegram-inspired sequence of focused Compose screens using Huddle's colors and typography.
- [ ] Start sign-up with an email entry screen and validate the address before continuing.
- [ ] Show a dedicated password screen with visibility toggle and clear validation.
- [ ] Follow with a name and profile-picture screen. Offer a random preset, selectable presets, and optional photo upload.
- [ ] Show a brief welcome transition after account creation and open the chat list.
- [ ] Give login its own email and password steps, with clear errors and a route back to sign-up.
- [ ] Add friendly Huddle bear sticker animations and subtle transitions throughout both journeys.
- [ ] Keep back navigation and entered values working between steps. Handle loading, network errors, and repeated taps.
- [ ] Respect reduced-motion settings and provide accessible labels and readable layouts with the keyboard open.
- [ ] Test sign-up, login, back navigation, validation, photo selection, and interrupted sessions.

## Generated usernames

- [ ] Generate a valid, unique username from the email's local part at registration. Handle collisions with a suffix and never expose the email address publicly.
- [ ] Provide an initial display name without asking for extra registration fields.
- [ ] Add username editing to the existing profile screen.
- [ ] Validate username format and availability on the server and show errors in the app.
- [ ] Keep user IDs and existing conversations unchanged when a username changes.
- [ ] Test collisions, invalid names, profile updates, and user search after a rename.

## Profile pictures

- [ ] Create a small set of selectable profile pictures for Huddle.
- [ ] Assign a random picture from that set when an account is created.
- [ ] Persist the selected picture ID and expose it in public profile responses.
- [ ] Add a picture selector to the existing profile screen so users can change their picture.
- [ ] Let users upload a custom profile picture from Android's photo picker.
- [ ] Validate image type, size, and dimensions on the server. Resize images and strip unnecessary metadata before storage.
- [ ] Store custom profile pictures in GridFS and serve them through an authorized endpoint.
- [ ] Remove replaced pictures and clean up failed uploads or pictures belonging to deleted accounts.
- [ ] Show upload progress, preview, and errors in the profile screen.
- [ ] Show the selected picture in chat lists, conversation headers, search results, and profiles.
- [ ] Provide a fallback for existing accounts and invalid picture IDs.
- [ ] Test preset selection, custom uploads, invalid files, replacement, and persistence across devices.
