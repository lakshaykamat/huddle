# Huddle TODO

## Core messaging gaps

- [x] Add emoji reactions with per-user reaction state and real-time updates.
- [x] Let users forward messages to another conversation while retaining the original sender and timestamp as quoted context.
- [x] Add message search within a conversation, with matching text highlighted and a way to jump to the message.
- [x] Add per-conversation notification controls, including a way to silence notifications for a chosen duration.
- [ ] Test reactions, forwarding, and search across realtime and reconnect flows.

## Find Huddle users from phone contacts

- [x] Add an optional phone number to account creation. Normalize formatted input to international E.164 format and enforce uniqueness for numbers that are provided.
- [x] Add an authenticated, capped server endpoint to match a user's address book numbers against registered Huddle accounts; return only matched public profiles and never expose the full account directory.
- [x] Explain the contacts permission before requesting it. Make it optional and allow users to skip or enable it later from the chats menu.
- [x] Read contacts on the device and show matched Huddle users on a Contacts page, with a direct start-chat action.
- [x] Handle permission denial, duplicate/invalid numbers, phone number changes, and contacts with no Huddle account gracefully.
- [x] Protect contact matching and avoid storing or logging uploaded address books; document the transient matching approach.
- [ ] Run the contact matching integration cases and Android permission/chat flow tests when a local MongoDB and Android test device are available.
- [ ] Test phone number registration, matching, permission flows, and starting a conversation from a contact.

## Store attachments in MongoDB GridFS

- [x] Replace filesystem attachment storage with a GridFS bucket using the existing MongoDB connection.
- [x] Stream uploads and downloads through GridFS while preserving the 25 MB limit, file validation, and conversation membership checks.
- [x] Store the GridFS file ID and required metadata with each attachment.
- [x] Update message and account deletion to remove associated GridFS files. Clean up uploads if message creation fails.
- [x] No migration is needed because the app has no deployed users or existing attachment data.
- [ ] Test uploads, downloads, authorization, deletion, and retrieval after a server restart.
- [x] Update setup and backup documentation for GridFS.

## Email and password accounts

- [x] Start registration with email and password, then collect the name and optional PFP in the onboarding journey below.
- [x] Require and normalize email for new accounts, enforce uniqueness, and retain password hashing.
- [x] Simplify login to email and password only.
- [x] No existing accounts need migration because the app has no deployed users.
- [ ] Test registration, duplicate emails, invalid credentials, login, and session refresh.

## Guided account and login journey

- [x] Design a welcoming, Telegram-inspired sequence of focused Compose screens using Huddle's colors and typography.
- [x] Start sign-up with an email entry screen and validate the address before continuing.
- [x] Show a dedicated password screen with visibility toggle and clear validation.
- [x] Follow with a name and profile-picture screen. Offer a random preset and selectable presets.
- [ ] Support optional photo upload in the sign-up profile-picture step.
- [x] Show a brief welcome transition after account creation and open the chat list.
- [x] Give login its own email and password steps, with clear errors and a route back to sign-up.
- [x] Add friendly Huddle bear sticker animations and subtle transitions throughout both journeys.
- [x] Keep back navigation and entered values working between steps. Handle loading, network errors, and repeated taps.
- [x] Respect reduced-motion settings and provide accessible labels and readable layouts with the keyboard open.
- [ ] Test sign-up, login, back navigation, validation, photo selection, and interrupted sessions.

## Generated usernames

- [x] Generate a valid, unique username from the email's local part at registration. Handle collisions with a suffix and never expose the email address publicly.
- [x] Provide an initial display name without asking for extra registration fields.
- [x] Add username editing to the existing profile screen.
- [x] Validate username format and availability on the server and show errors in the app.
- [x] Keep user IDs and existing conversations unchanged when a username changes.
- [ ] Test collisions, invalid names, profile updates, and user search after a rename.

## Profile pictures

- [x] Create a small set of selectable profile pictures for Huddle.
- [x] Assign a random picture from that set when an account is created.
- [x] Persist the selected picture ID and expose it in public profile responses.
- [x] Add a picture selector to the existing profile screen so users can change their picture.
- [x] Let users upload a custom profile picture from Android's photo picker.
- [x] Validate image type, size, and dimensions on the server. Resize images and strip unnecessary metadata before storage.
- [x] Store custom profile pictures in GridFS and serve them through an authorized endpoint.
- [x] Remove replaced pictures and clean up failed uploads or pictures belonging to deleted accounts.
- [x] Show upload progress, preview, and errors in the profile screen.
- [x] Show the selected picture in chat lists, conversation headers, search results, and profiles.
- [x] Provide a fallback for existing accounts and invalid picture IDs.
- [ ] Test preset selection, custom uploads, invalid files, replacement, and persistence across devices.
