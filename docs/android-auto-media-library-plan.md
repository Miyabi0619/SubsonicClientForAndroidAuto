# Android Auto Media Library Implementation Plan

## Goal

Expose a minimal Subsonic-compatible media library to Android Auto. Android Auto will not render a custom app UI. It will discover a Media3 `MediaLibraryService`, browse the media tree exposed by the service, and send playback commands to the service's `ExoPlayer`.

## Repository State

This repository is currently an Android app skeleton. It does not contain the phone-oriented Subsonic client implementation, existing `PlayerService`, repositories, or UI screens. Because of that, the first implementation in this repository adds a small Android Auto-focused playback service and a small Subsonic REST helper.

## Implementation Scope

1. Add Media3 dependencies:
   - `media3-session`
   - `media3-exoplayer`
2. Add a `PlayerService` that extends `MediaLibraryService`.
3. Create a `MediaLibrarySession` backed by a single `ExoPlayer`.
4. Add Android Auto metadata:
   - `app/src/main/res/xml/automotive_app_desc.xml`
   - `com.google.android.gms.car.application` manifest metadata.
5. Add service discovery intent filters:
   - `androidx.media3.session.MediaLibraryService`
   - `androidx.media3.session.MediaSessionService`
   - `android.media.browse.MediaBrowserService`
6. Add a minimal launcher Activity that edits Subsonic connection settings.
7. Store Subsonic connection settings with the same keys used by the existing phone app.

## Media Tree

Stable media IDs:

- `root`
  - `random`
  - `playlists`
- `random`
  - songs from `getRandomSongs`
- `playlists`
  - playlist folders from `getPlaylists`
- `playlist:{id}`
  - songs from `getPlaylist(id)`

Root children:

- `ランダム再生`
  - browsable: true
  - playable: false
- `プレイリスト`
  - browsable: true
  - playable: false

Song items:

- media ID: Subsonic song ID
- URI: authenticated `stream.view` URL
- title, artist, album title, artwork URI where available
- browsable: false
- playable: true

Playlist items:

- media ID: `playlist:{id}`
- title: playlist name
- browsable: true
- playable: false

## Settings

The Android Auto app copies the existing phone app setting names and adapts them for this Java-only skeleton project.

Credential settings use app `SharedPreferences` named `credentials`:

- `server_url`
- `username`
- `password`

App settings use app `SharedPreferences` named `app_settings`:

- `max_bit_rate`

These names mirror the existing app's `CredentialsStore` and `AppSettingsStore` keys. The underlying storage is `SharedPreferences` here because this repository does not currently enable Kotlin or DataStore.

## Error Handling

The service must not crash when Android Auto connects before the Activity is launched.

Fallback behavior:

- Missing or blank settings: return a non-playable `ログインが必要です` item.
- API failure: return a non-playable `読み込みに失敗しました` item.
- Empty playlists or empty API responses: return an empty list.
- Missing song or playlist IDs: return a non-playable placeholder item.

## Verification

Minimum local verification:

- `./gradlew assembleDebug` succeeds.
- Manifest contains Android Auto media metadata.
- `PlayerService` exposes `androidx.media3.session.MediaLibraryService`.

Manual Android Auto / Desktop Head Unit verification:

- App appears as a media app.
- Android Auto shows `ランダム再生` and `プレイリスト`.
- Random songs and playlist songs browse without crashing.
- Selecting a song starts playback.
- Play, pause, next, and previous work from Android Auto controls.
- Logged-out and network-failure states do not crash the service.

## How To Use

1. Install and launch the phone app once.
2. Enter the Subsonic server URL, username, password, and streaming quality.
3. Tap `保存`.
4. Open Android Auto or Desktop Head Unit.
5. Select `SubsonicClientForAndroidAuto` from media apps.
6. Browse `ランダム再生` or `プレイリスト` and select a song.
