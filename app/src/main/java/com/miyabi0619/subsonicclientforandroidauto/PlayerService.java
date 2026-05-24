package com.miyabi0619.subsonicclientforandroidauto;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaLibraryService.LibraryParams;
import androidx.media3.session.MediaLibraryService.MediaLibrarySession;
import androidx.media3.session.MediaSession;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerService extends MediaLibraryService {

    private static final String TAG = "SCAA.PlayerService";
    private static final String BUILD_MARKER = "aa-debug-2026-05-24-1658";
    private static final String MEDIA_ID_ROOT = "root";
    private static final String MEDIA_ID_RANDOM = "random";
    private static final String MEDIA_ID_PLAYLISTS = "playlists";
    private static final String MEDIA_ID_PLAYLIST_PREFIX = "playlist:";
    private static final String SONG_METADATA_CACHE_PREFS = "song_metadata_cache";
    private static final int RANDOM_SONG_COUNT = 50;
    private static final boolean ENABLE_REMOTE_ARTWORK = false;

    private ExoPlayer player;
    private MediaLibrarySession mediaLibrarySession;
    private ExecutorService executor;
    private SubsonicSettingsStore settingsStore;
    private SubsonicClient subsonicClient;
    private SharedPreferences songMetadataCachePreferences;
    private final Map<String, Song> songCache = new ConcurrentHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "onCreate build=" + BUILD_MARKER);
        player = new ExoPlayer.Builder(this)
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(
                                5_000,
                                30_000,
                                750,
                                1_000
                        )
                        .setPrioritizeTimeOverSizeThresholds(true)
                        .build())
                .build();
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                true
        );
        player.setHandleAudioBecomingNoisy(true);
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        player.setPlayWhenReady(false);
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        player.addListener(new Player.Listener() {
            @Override
            public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
                Log.d(TAG, "onMediaItemTransition mediaId="
                        + (mediaItem == null ? null : mediaItem.mediaId)
                        + " title="
                        + (mediaItem == null ? null : mediaItem.mediaMetadata.title)
                        + " reason=" + reason);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                Log.d(TAG, "onIsPlayingChanged isPlaying=" + isPlaying);
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                Log.d(TAG, "onPlaybackStateChanged state=" + playbackState);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.w(TAG, "onPlayerError code=" + error.errorCode + " message=" + error.getMessage(), error);
            }
        });
        executor = Executors.newSingleThreadExecutor();
        songMetadataCachePreferences = getSharedPreferences(SONG_METADATA_CACHE_PREFS, Context.MODE_PRIVATE);
        settingsStore = new SubsonicSettingsStore(this);
        subsonicClient = new SubsonicClient(settingsStore);
        mediaLibrarySession = new MediaLibrarySession.Builder(this, player, new LibraryCallback())
                .setSessionActivity(createSessionActivityPendingIntent())
                .build();
    }

    private PendingIntent createSessionActivityPendingIntent() {
        Intent intent = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    @Nullable
    @Override
    public MediaLibrarySession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        Log.d(TAG, "onGetSession package=" + controllerInfo.getPackageName());
        return mediaLibrarySession;
    }

    @Override
    public void onDestroy() {
        Log.d(TAG, "onDestroy");
        if (mediaLibrarySession != null) {
            mediaLibrarySession.release();
            mediaLibrarySession = null;
        }
        if (player != null) {
            player.stop();
            player.clearMediaItems();
            player.release();
            player = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        super.onDestroy();
    }

    private final class LibraryCallback implements MediaLibrarySession.Callback {

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                MediaLibrarySession session,
                MediaSession.ControllerInfo browser,
                @Nullable LibraryParams params
        ) {
            Log.d(TAG, "onGetLibraryRoot package=" + browser.getPackageName());
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params));
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
                MediaLibrarySession session,
                MediaSession.ControllerInfo browser,
                String parentId,
                int page,
                int pageSize,
                @Nullable LibraryParams params
        ) {
            Log.d(TAG, "onGetChildren parentId=" + parentId + " page=" + page + " pageSize=" + pageSize);
            return runLibraryTask(params, () -> {
                if (MEDIA_ID_ROOT.equals(parentId)) {
                    List<MediaItem> items = new ArrayList<>();
                    items.add(folderItem(MEDIA_ID_RANDOM, "ランダム再生"));
                    items.add(folderItem(MEDIA_ID_PLAYLISTS, "プレイリスト"));
                    return items;
                }
                if (MEDIA_ID_RANDOM.equals(parentId)) {
                    return songsToMediaItems(subsonicClient.getRandomSongs(RANDOM_SONG_COUNT));
                }
                if (MEDIA_ID_PLAYLISTS.equals(parentId)) {
                    return playlistsToMediaItems(subsonicClient.getPlaylists());
                }
                if (parentId.startsWith(MEDIA_ID_PLAYLIST_PREFIX)) {
                    String playlistId = parentId.substring(MEDIA_ID_PLAYLIST_PREFIX.length());
                    return songsToMediaItems(subsonicClient.getPlaylistSongs(playlistId));
                }
                return new ArrayList<>();
            }, page, pageSize);
        }

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
                MediaLibrarySession session,
                MediaSession.ControllerInfo browser,
                String mediaId
        ) {
            Log.d(TAG, "onGetItem mediaId=" + mediaId);
            if (MEDIA_ID_ROOT.equals(mediaId)) {
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem(), null));
            }
            if (MEDIA_ID_RANDOM.equals(mediaId)) {
                return Futures.immediateFuture(LibraryResult.ofItem(folderItem(MEDIA_ID_RANDOM, "ランダム再生"), null));
            }
            if (MEDIA_ID_PLAYLISTS.equals(mediaId)) {
                return Futures.immediateFuture(LibraryResult.ofItem(folderItem(MEDIA_ID_PLAYLISTS, "プレイリスト"), null));
            }

            SettableFuture<LibraryResult<MediaItem>> future = SettableFuture.create();
            executor.execute(() -> {
                MediaItem item;
                if (subsonicClient.hasSettings()) {
                    item = playableItemForSongId(mediaId, null);
                } else {
                    item = loginRequiredItem();
                }
                future.set(LibraryResult.ofItem(item, null));
            });
            return future;
        }

        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(
                MediaSession session,
                MediaSession.ControllerInfo controller,
                List<MediaItem> mediaItems
        ) {
            Log.d(TAG, "onAddMediaItems count=" + mediaItems.size());
            List<MediaItem> resolved = new ArrayList<>();
            for (MediaItem item : mediaItems) {
                if (subsonicClient.hasSettings()) {
                    Log.d(TAG, "Fast resolving incoming media item mediaId="
                            + item.mediaId
                            + " incomingTitle="
                            + item.mediaMetadata.title
                            + " hasUri="
                            + (item.localConfiguration != null && item.localConfiguration.uri != null));
                    resolved.add(playableItemForPlayback(item));
                } else {
                    resolved.add(loginRequiredItem());
                }
            }
            return Futures.immediateFuture(resolved);
        }

        @Override
        public ListenableFuture<LibraryResult<Void>> onSearch(
                MediaLibrarySession session,
                MediaSession.ControllerInfo browser,
                String query,
                @Nullable LibraryParams params
        ) {
            Log.d(TAG, "onSearch query=" + query);
            return Futures.immediateFuture(LibraryResult.ofVoid(params));
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(
                MediaLibrarySession session,
                MediaSession.ControllerInfo browser,
                String query,
                int page,
                int pageSize,
                @Nullable LibraryParams params
        ) {
            Log.d(TAG, "onGetSearchResult query=" + query + " page=" + page + " pageSize=" + pageSize);
            return runLibraryTask(params, () -> songsToMediaItems(subsonicClient.searchSongs(query)), page, pageSize);
        }
    }

    private ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> runLibraryTask(
            @Nullable LibraryParams params,
            LibraryTask task,
            int page,
            int pageSize
    ) {
        SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        executor.execute(() -> {
            List<MediaItem> items;
            if (!subsonicClient.hasSettings()) {
                Log.w(TAG, "Missing Subsonic settings");
                items = new ArrayList<>();
                items.add(loginRequiredItem());
            } else {
                try {
                    items = task.load();
                    settingsStore.clearLastError();
                    Log.d(TAG, "Loaded media items count=" + items.size());
                } catch (Exception e) {
                    String cause = errorMessage(e);
                    settingsStore.saveLastError(cause);
                    Log.w(TAG, "Failed to load media items: " + cause, e);
                    items = new ArrayList<>();
                    items.add(loadFailedItem(cause));
                }
            }
            future.set(LibraryResult.ofItemList(paged(items, page, pageSize), params));
        });
        return future;
    }

    private List<MediaItem> songsToMediaItems(List<Song> songs) {
        List<MediaItem> items = new ArrayList<>();
        for (Song song : songs) {
            if (song.id == null || song.id.isEmpty()) {
                items.add(unavailableItem(song.title == null ? "再生できない曲" : song.title));
            } else {
                cacheSong(song);
                items.add(songToMediaItem(song));
            }
        }
        return items;
    }

    private List<MediaItem> playlistsToMediaItems(List<Playlist> playlists) {
        List<MediaItem> items = new ArrayList<>();
        for (Playlist playlist : playlists) {
            if (playlist.id == null || playlist.id.isEmpty()) {
                items.add(unavailableItem(playlist.name == null ? "プレイリスト" : playlist.name));
            } else {
                items.add(playlistToMediaItem(playlist));
            }
        }
        return items;
    }

    private MediaItem songToMediaItem(Song song) {
        Uri artworkUri = remoteArtworkUri(song.coverArt);
        return new MediaItem.Builder()
                .setMediaId(song.id)
                .setUri(subsonicClient.buildStreamUrl(song.id))
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(song.title == null ? "Untitled" : song.title)
                        .setArtist(song.artist == null || song.artist.isEmpty() ? "[Unknown Artist]" : song.artist)
                        .setAlbumTitle(song.album)
                        .setArtworkUri(artworkUri)
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build())
                .build();
    }

    private MediaItem playlistToMediaItem(Playlist playlist) {
        Uri artworkUri = remoteArtworkUri(playlist.coverArt);
        return new MediaItem.Builder()
                .setMediaId(MEDIA_ID_PLAYLIST_PREFIX + playlist.id)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(playlist.name == null ? "プレイリスト" : playlist.name)
                        .setSubtitle(playlist.songCount == null ? null : playlist.songCount + "曲")
                        .setArtworkUri(artworkUri)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build())
                .build();
    }

    private MediaItem playableItemForSongId(String mediaId, @Nullable MediaMetadata metadata) {
        if (mediaId == null || mediaId.isEmpty() || mediaId.startsWith("unavailable:")) {
            return unavailableItem("再生できません");
        }
        if (needsMetadataResolve(mediaId, metadata)) {
            Song cachedSong = cachedSongForId(mediaId);
            if (cachedSong != null) {
                Log.d(TAG, "Resolved mediaId from cache mediaId=" + mediaId + " title=" + cachedSong.title);
                return songToMediaItem(cachedSong);
            }
            try {
                Song song = subsonicClient.getSong(mediaId);
                if (song != null && song.id != null && !song.id.isEmpty()) {
                    cacheSong(song);
                    Log.d(TAG, "Resolved mediaId from getSong mediaId=" + mediaId + " title=" + song.title);
                    return songToMediaItem(song);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to resolve song metadata mediaId=" + mediaId, e);
            }
        }
        return mediaItemFor(mediaId, subsonicClient.buildStreamUrl(mediaId), metadata);
    }

    private MediaItem playableItemForPlayback(MediaItem item) {
        String mediaId = item.mediaId;
        if (mediaId == null || mediaId.isEmpty() || mediaId.startsWith("unavailable:")) {
            return unavailableItem("再生できません");
        }
        Song cachedSong = cachedSongForId(mediaId);
        if (cachedSong != null) {
            return songToMediaItem(cachedSong);
        }
        String uri = item.localConfiguration != null && item.localConfiguration.uri != null
                ? item.localConfiguration.uri.toString()
                : subsonicClient.buildStreamUrl(mediaId);
        return mediaItemFor(mediaId, uri, item.mediaMetadata);
    }

    private MediaItem mediaItemFor(String mediaId, String uri, @Nullable MediaMetadata metadata) {
        MediaMetadata resolvedMetadata = new MediaMetadata.Builder()
                .setTitle(metadata == null || metadata.title == null ? mediaId : metadata.title)
                .setArtist(metadata == null || metadata.artist == null ? "" : metadata.artist)
                .setAlbumTitle(metadata == null ? null : metadata.albumTitle)
                .setArtworkUri(ENABLE_REMOTE_ARTWORK && metadata != null ? metadata.artworkUri : null)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .build();
        return new MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(uri)
                .setMediaMetadata(resolvedMetadata)
                .build();
    }

    private boolean needsMetadataResolve(String mediaId, @Nullable MediaMetadata metadata) {
        if (metadata == null || metadata.title == null) {
            return true;
        }
        String title = metadata.title.toString();
        return title.isEmpty() || title.equals(mediaId);
    }

    @Nullable
    private Uri remoteArtworkUri(@Nullable String coverArtId) {
        if (!ENABLE_REMOTE_ARTWORK || coverArtId == null || coverArtId.isEmpty()) {
            return null;
        }
        return Uri.parse(subsonicClient.buildCoverArtUrl(coverArtId));
    }

    private void cacheSong(Song song) {
        if (song.id == null || song.id.isEmpty()) {
            return;
        }
        songCache.put(song.id, song);
        try {
            JSONObject json = new JSONObject()
                    .put("id", song.id)
                    .put("title", song.title)
                    .put("artist", song.artist)
                    .put("album", song.album)
                    .put("coverArt", song.coverArt);
            songMetadataCachePreferences.edit().putString(song.id, json.toString()).apply();
        } catch (JSONException e) {
            Log.w(TAG, "Failed to persist song metadata mediaId=" + song.id, e);
        }
    }

    @Nullable
    private Song cachedSongForId(String mediaId) {
        Song memorySong = songCache.get(mediaId);
        if (memorySong != null) {
            return memorySong;
        }
        String rawJson = songMetadataCachePreferences.getString(mediaId, null);
        if (rawJson == null) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(rawJson);
            Song song = new Song(
                    nullableJsonString(json, "id"),
                    nullableJsonString(json, "title"),
                    nullableJsonString(json, "artist"),
                    nullableJsonString(json, "album"),
                    nullableJsonString(json, "coverArt")
            );
            if (song.id != null && !song.id.isEmpty()) {
                songCache.put(song.id, song);
                return song;
            }
        } catch (JSONException e) {
            Log.w(TAG, "Failed to read persisted song metadata mediaId=" + mediaId, e);
        }
        return null;
    }

    @Nullable
    private String nullableJsonString(JSONObject object, String key) {
        return object.has(key) && !object.isNull(key) ? object.optString(key, null) : null;
    }

    private MediaItem rootItem() {
        return folderItem(MEDIA_ID_ROOT, "Subsonic");
    }

    private MediaItem folderItem(String mediaId, String title) {
        return new MediaItem.Builder()
                .setMediaId(mediaId)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(title)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build())
                .build();
    }

    private MediaItem loginRequiredItem() {
        return unavailableItem("ログインが必要です");
    }

    private MediaItem loadFailedItem(String cause) {
        return unavailableItem("読み込みに失敗しました", cause);
    }

    private MediaItem unavailableItem(String title) {
        return unavailableItem(title, null);
    }

    private MediaItem unavailableItem(String title, @Nullable String subtitle) {
        return new MediaItem.Builder()
                .setMediaId("unavailable:" + title)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(title)
                        .setSubtitle(subtitle)
                        .setIsBrowsable(false)
                        .setIsPlayable(false)
                        .build())
                .build();
    }

    private String errorMessage(Exception e) {
        String className = e.getClass().getSimpleName();
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return className;
        }
        return className + ": " + message;
    }

    private List<MediaItem> paged(List<MediaItem> items, int page, int pageSize) {
        if (pageSize == Integer.MAX_VALUE) {
            return items;
        }
        int fromIndex = Math.max(page, 0) * Math.max(pageSize, 0);
        if (fromIndex >= items.size()) {
            return new ArrayList<>();
        }
        int toIndex = Math.min(fromIndex + pageSize, items.size());
        return new ArrayList<>(items.subList(fromIndex, toIndex));
    }

    private interface LibraryTask {
        List<MediaItem> load() throws IOException, JSONException;
    }

    private static final class SubsonicClient {
        private static final String API_VERSION = "1.16.0";
        private static final String CLIENT_NAME = "SubsonicClientForAndroidAuto";
        private static final String SALT_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

        private final SubsonicSettingsStore settingsStore;
        private final Random random = new Random();

        SubsonicClient(SubsonicSettingsStore settingsStore) {
            this.settingsStore = settingsStore;
        }

        boolean hasSettings() {
            return settingsStore.hasCredentials();
        }

        List<Song> getRandomSongs(int count) throws IOException, JSONException {
            Log.d(TAG, "Subsonic request getRandomSongs size=" + count);
            Map<String, String> params = new HashMap<>();
            params.put("size", String.valueOf(count));
            JSONObject body = request("getRandomSongs.view", params);
            return parseSongs(body.optJSONObject("randomSongs"), "song");
        }

        List<Playlist> getPlaylists() throws IOException, JSONException {
            Log.d(TAG, "Subsonic request getPlaylists");
            JSONObject body = request("getPlaylists.view", new HashMap<>());
            JSONObject playlists = body.optJSONObject("playlists");
            JSONArray array = childArray(playlists, "playlist");
            List<Playlist> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    result.add(new Playlist(
                            nullableString(item, "id"),
                            nullableString(item, "name"),
                            item.has("songCount") ? item.optInt("songCount") : null,
                            nullableString(item, "coverArt")
                    ));
                }
            }
            return result;
        }

        List<Song> getPlaylistSongs(String playlistId) throws IOException, JSONException {
            Log.d(TAG, "Subsonic request getPlaylist id=" + playlistId);
            Map<String, String> params = new HashMap<>();
            params.put("id", playlistId);
            JSONObject body = request("getPlaylist.view", params);
            return parseSongs(body.optJSONObject("playlist"), "entry");
        }

        @Nullable
        Song getSong(String songId) throws IOException, JSONException {
            Log.d(TAG, "Subsonic request getSong id=" + songId);
            Map<String, String> params = new HashMap<>();
            params.put("id", songId);
            JSONObject body = request("getSong.view", params);
            JSONObject song = body.optJSONObject("song");
            if (song == null) {
                return null;
            }
            return new Song(
                    nullableString(song, "id"),
                    nullableString(song, "title"),
                    nullableString(song, "artist"),
                    nullableString(song, "album"),
                    nullableString(song, "coverArt")
            );
        }

        List<Song> searchSongs(String query) throws IOException, JSONException {
            Log.d(TAG, "Subsonic request search3");
            Map<String, String> params = new HashMap<>();
            params.put("query", query);
            JSONObject body = request("search3.view", params);
            return parseSongs(body.optJSONObject("searchResult3"), "song");
        }

        String buildStreamUrl(String songId) {
            Map<String, String> params = authParams();
            params.put("id", songId);
            int maxBitRate = settingsStore.getMaxBitRate();
            if (maxBitRate > 0) {
                params.put("maxBitRate", String.valueOf(maxBitRate));
            }
            return buildUrl("stream.view", params);
        }

        String buildCoverArtUrl(String coverArtId) {
            Map<String, String> params = authParams();
            params.put("id", coverArtId);
            params.put("size", "300");
            return buildUrl("getCoverArt.view", params);
        }

        private JSONObject request(String endpoint, Map<String, String> params) throws IOException, JSONException {
            params.putAll(authParams());
            HttpURLConnection connection = (HttpURLConnection) new URL(buildUrl(endpoint, params)).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("GET");
            int code = connection.getResponseCode();
            Log.d(TAG, "Subsonic response endpoint=" + endpoint + " code=" + code);
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String response = readStream(stream);
            connection.disconnect();
            if (code < 200 || code >= 300) {
                throw new IOException(endpoint + " HTTP " + code + ": " + shorten(response));
            }
            JSONObject envelope = new JSONObject(response).optJSONObject("subsonic-response");
            if (envelope == null) {
                throw new IOException(endpoint + " empty Subsonic response");
            }
            JSONObject error = envelope.optJSONObject("error");
            if (error != null) {
                throw new IOException(endpoint + " Subsonic error " + error.optInt("code") + ": "
                        + error.optString("message", "Subsonic API error"));
            }
            return envelope;
        }

        private String shorten(String value) {
            if (value == null) {
                return "";
            }
            String compact = value.replace('\n', ' ').replace('\r', ' ').trim();
            return compact.length() > 160 ? compact.substring(0, 160) + "..." : compact;
        }

        private List<Song> parseSongs(@Nullable JSONObject parent, String key) {
            JSONArray array = childArray(parent, key);
            List<Song> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    result.add(new Song(
                            nullableString(item, "id"),
                            nullableString(item, "title"),
                            nullableString(item, "artist"),
                            nullableString(item, "album"),
                            nullableString(item, "coverArt")
                    ));
                }
            }
            return result;
        }

        private JSONArray childArray(@Nullable JSONObject parent, String key) {
            if (parent == null || !parent.has(key) || parent.isNull(key)) {
                return new JSONArray();
            }
            JSONArray array = parent.optJSONArray(key);
            if (array != null) {
                return array;
            }
            JSONObject single = parent.optJSONObject(key);
            JSONArray wrapped = new JSONArray();
            if (single != null) {
                wrapped.put(single);
            }
            return wrapped;
        }

        private Map<String, String> authParams() {
            String salt = generateSalt();
            Map<String, String> params = new HashMap<>();
            params.put("u", settingsStore.getUsername());
            params.put("t", md5(settingsStore.getPassword() + salt));
            params.put("s", salt);
            params.put("v", API_VERSION);
            params.put("c", CLIENT_NAME);
            params.put("f", "json");
            return params;
        }

        private String buildUrl(String endpoint, Map<String, String> params) {
            StringBuilder builder = new StringBuilder(restBaseUrl()).append(endpoint).append("?");
            boolean first = true;
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (!first) {
                    builder.append("&");
                }
                first = false;
                builder.append(urlEncode(entry.getKey()))
                        .append("=")
                        .append(urlEncode(entry.getValue()));
            }
            return builder.toString();
        }

        private String restBaseUrl() {
            String serverUrl = settingsStore.getServerUrl().trim();
            if (!serverUrl.isEmpty() && !serverUrl.contains("://")) {
                serverUrl = "https://" + serverUrl;
            }
            while (serverUrl.endsWith("/")) {
                serverUrl = serverUrl.substring(0, serverUrl.length() - 1);
            }
            if (serverUrl.endsWith("/rest")) {
                return serverUrl + "/";
            }
            return serverUrl + "/rest/";
        }

        private String generateSalt() {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                builder.append(SALT_CHARS.charAt(random.nextInt(SALT_CHARS.length())));
            }
            return builder.toString();
        }

        private String md5(String value) {
            try {
                MessageDigest digest = MessageDigest.getInstance("MD5");
                byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
                StringBuilder builder = new StringBuilder();
                for (byte b : bytes) {
                    builder.append(String.format(Locale.US, "%02x", b));
                }
                return builder.toString();
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        private String urlEncode(String value) {
            try {
                return URLEncoder.encode(value == null ? "" : value, "UTF-8");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private String readStream(InputStream stream) throws IOException {
            if (stream == null) {
                return "";
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
            reader.close();
            return builder.toString();
        }

        private String nullableString(JSONObject object, String key) {
            return object.has(key) && !object.isNull(key) ? object.optString(key, null) : null;
        }
    }

    private static final class Song {
        final String id;
        final String title;
        final String artist;
        final String album;
        final String coverArt;

        Song(String id, String title, String artist, String album, String coverArt) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.coverArt = coverArt;
        }
    }

    private static final class Playlist {
        final String id;
        final String name;
        final Integer songCount;
        final String coverArt;

        Playlist(String id, String name, Integer songCount, String coverArt) {
            this.id = id;
            this.name = name;
            this.songCount = songCount;
            this.coverArt = coverArt;
        }
    }
}
