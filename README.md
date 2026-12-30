# Valence

[Русский](README.ru.md) | English

**Valence** is a [Matrix](https://matrix.org/) client for Android written from scratch in Java: the platform's own
widgets, Java 17 and two AndroidX libraries (RecyclerView, Room). No SDK, no UI toolkit, no analytics, no crash
reporting. One universal APK of about 1.4 MB; the on-device translator of messages is an optional module
downloaded from the site when it is switched on.

* Website: <https://valence.rezvorck.ru/>
* Downloads: [GitHub Releases](https://github.com/rezvorck/valence/releases) - one universal APK; the APK in the
  repository is unsigned, the maintainer signs it before publishing
* Problems and suggestions: [GitHub issues](https://github.com/rezvorck/valence/issues)
* Changelog: [CHANGELOG.md](CHANGELOG.md)

## Features

* **Sign-in.** OpenID Connect in the browser or a password, homeserver discovery; an expired session refreshes its
  token instead of ending.
* **End-to-end encryption.** Olm and Megolm implemented in the app: verified devices, a recovery key, key export and
  import; the devices of the account are listed and can be deleted (on a server that hands sign-in to an account
  service - through its web page).
* **Chats.** Personal chats, private and public groups, channels, forums with their rooms; invitations, members and
  their roles, the full settings of a room; the profile of every user - the avatar, the name, the address, the
  devices, the ignored list - and contacts kept in the account, so they are the same on every device.
* **Timeline.** Formatted text with a live preview, edits, reactions, replies, threads, pinned messages, polls,
  stickers, pictures, files, voice messages, locations and live locations, mentions, read receipts, typing.
* **Calls.** Voice and video calls inside the app, one-to-one and in groups, end-to-end encrypted; the page is served
  from `valence.rezvorck.ru/valence/call/`, with the GitHub Pages mirror and the upstream server as the fallbacks.
* **Search.** The chat list, and the server-side search of a room (unencrypted rooms).
* **Notifications.** Per room - all messages, mentions only or silent - by push where the device offers it,
  through UnifiedPush, or an optional background sync.
* **Appearance.** Light, dark or the system theme, the text size, colour schemes, a font of choice (the system one, several free fonts
  downloaded from the site when picked - SIL Open Font License, the licences in `site/fonts` - or the user's own file); more languages can be added.
* **The journal.** An in-app log of what the app did; it carries no message texts or other private data and leaves
  the device only when the user shares it.

## Privacy

* No analytics, no crash reporting: the app talks to the user's homeserver and to the service delivering its push
  notifications, to nothing else.
* The tokens are sealed in the Android Keystore; the local data is wiped when the session ends; `allowBackup` is off.
* Without a push service nothing runs in the background unless the user opts into a periodic sync.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | the Matrix server, the media, the push |
| `ACCESS_NETWORK_STATE` | «Wi-Fi only» for media, the state of the network for sync |
| `RECORD_AUDIO` | voice messages and calls (asked for when needed) |
| `CAMERA` | video calls, recording a video (asked for when needed) |
| `POST_NOTIFICATIONS` | message notifications (Android 13+) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | the optional background sync and a running call |

## Building

Requirements: JDK 17 and an Android SDK with platform 37 and build-tools 37.0.0 (the translator module's task runs that
version's `d8`; Gradle and Android Gradle Plugin are fixed by the wrapper and the build script). The SDK is found through
`ANDROID_HOME`, `ANDROID_SDK_ROOT` or `local.properties`.

```sh
./gradlew :app:assembleRelease     # R8 and resource shrinking on
./gradlew :translator:assembleRelease   # the translator's module: site/modules/translator_<version>-<abi>.zip for the site
                                        # and its GitHub Pages mirror, and build/translator_<version>.txt with the lines for ModuleInfo.java
```

The APK is `app/build/outputs/apk/release/app-release-unsigned.apk` - unsigned on purpose: the project carries no
signing configuration, the release is signed by the maintainer (`apksigner sign`). `app/build/outputs/mapping/release/mapping.txt`
maps the obfuscated frames of the app's journal back; the keep rules live in `app/src/release/keepRules/`.
Google push is compiled in but stays inactive unless `app/valence.properties` (git-ignored) carries `appId`,
`apiKey`, `projectId` and `senderId` - the Firebase values of a project for this package; without
them the app offers UnifiedPush only.

The `site/` folder is the web site and a GitHub Pages project site, https://rezvorck.github.io/valence/, published from the
`main` branch by `.github/workflows/pages.yml`; the app asks the site first and that mirror second when it downloads the
translator module (size and SHA-256 are checked either way).

Everything that needs a View or the platform is tested on the device with another Matrix client as the second
side; the journal (`Settings -> Journal`) is the record of every run.

## License

Valence is free software under the [GNU Affero General Public License](https://www.gnu.org/licenses/agpl-3.0.html),
version 3 only; the full text is in [LICENSE](LICENSE). The AndroidX libraries it uses (RecyclerView, Room) are
distributed by Google under the Apache License 2.0.

The embedded call page is a modified build of an AGPL-3.0 web application; its corresponding source is available at
<https://github.com/element-hq/element-call>.
