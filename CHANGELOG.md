Changelog
=========

1.0.1 - 30 December 2026
------------------------

* Sending: a picture, a video, a file or a voice message appears in the chat at once as it will look, with a notification for the upload and the
  send (retry after a failure, swipe to cancel); media, stickers, polls and locations work inside threads.
* Threads: replies, reactions and edits show inside the thread; the room's thread line is updated at once.
* The timeline: the highlight of a jumped-to message stays until Back; messages keep the order of their publication after a jump to a pinned,
  a forwarded or a found message; a reply to your message counts as a mention.
* The profile of a user shows the presence (online, last seen), refreshed while it is open.
* Appearance: a font of choice - the system one, free fonts downloaded on demand (SIL Open Font License) or your own file.
* A check for updates (once a day and from «About») with a notification leading to the release page; «Mark as read» in the chat list and in the
  forum's room list; «Clear cache» also removes the downloaded fonts.
* Fixes: a tap on a message opens its menu; Back clears a selection first; the time of a message is the same size in every bubble; the
  live-location card stands at the time of its start; the journal carries no file names, push topics or tokens.
* The font picker opens at once when the list is known and no longer closes the app when the list arrives after the screen is gone.
* The report of the previous crash is read off the main thread and logged.
* A tap on any sticker opens its pack when the pack is installed (the sticker is looked up by its address), with or without the pack link
  the app adds to its own stickers; an unknown pack opens the stickers with a note.
* The thread line of a message (the count and the last reply) is updated at once as a reply arrives.
* The notification mode of a room (the dialog and the mute toggle) opens from the stored rules at once; the rules are refreshed in the
  background.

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
