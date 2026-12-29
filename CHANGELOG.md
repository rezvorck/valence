Changelog
=========

1.0.0 - 29 December 2026
------------------------

The first release under the name Valence (the package `ru.rezvorck.valence`). Valence is a Matrix client for Android written from scratch in Java, without an SDK or a UI
library: one universal APK of about 1.5 MB; the on-device translator of messages is an optional module.

* Sign-in through OpenID Connect in the browser or with a password, homeserver discovery, a refreshing session.
* End-to-end encryption (Olm and Megolm in the app): verified devices, a recovery key, key export and import.
* Personal chats, private and public groups, channels and forums with their rooms; invitations, members and their
  roles, the full settings of a room; the profile of every user (the avatar, the name, the address, the devices,
  the ignored list) and contacts kept in the account.
* The timeline: formatted text with a live preview, edits, reactions, replies, threads, pinned messages, polls,
  stickers, pictures, files, voice messages, locations and live locations, an on-device translator of messages,
  mentions, read receipts, typing.
* Voice and video calls inside the app, end-to-end encrypted.
* The devices of the account: the list, verification, deletion (through the account's web page on a server that
  delegates sign-in).
* Captions for pictures, videos and files; the room background (a built-in pattern or a picture); the accent colour
  of the scheme (default, system or a custom colour); the portrait lock.
* Search in the chat list and on the server; notifications per room through push (UnifiedPush, or the device's push
  service) or an optional background sync; light, dark and system themes; English and Russian; an in-app journal.
* Free software under the GNU Affero General Public License, version 3 only (`LICENSE`).

0.2.0-beta - 12 December 2026
-----------------------------

End-to-end encryption, push notifications, media in the timeline, voice messages, polls, threads, the server
search, the emoji picker and the full-screen viewer.

0.1.0-alpha - 9 December 2026
-----------------------------

The first build: sign-in, sync, the chat list, the timeline and sending, the room settings.
