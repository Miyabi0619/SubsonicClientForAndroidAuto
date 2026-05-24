package com.miyabi0619.subsonicclientforandroidauto;

import android.content.Context;
import android.content.SharedPreferences;

public final class SubsonicSettingsStore {

    private static final String CREDENTIALS_PREFS_NAME = "credentials";
    private static final String APP_SETTINGS_PREFS_NAME = "app_settings";

    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_PASSWORD = "password";
    private static final String KEY_MAX_BIT_RATE = "max_bit_rate";
    private static final String KEY_LAST_ERROR = "last_error";

    private final SharedPreferences credentialsPreferences;
    private final SharedPreferences appSettingsPreferences;

    public SubsonicSettingsStore(Context context) {
        Context appContext = context.getApplicationContext();
        credentialsPreferences = appContext.getSharedPreferences(CREDENTIALS_PREFS_NAME, Context.MODE_PRIVATE);
        appSettingsPreferences = appContext.getSharedPreferences(APP_SETTINGS_PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getServerUrl() {
        return read(credentialsPreferences, KEY_SERVER_URL);
    }

    public String getUsername() {
        return read(credentialsPreferences, KEY_USERNAME);
    }

    public String getPassword() {
        String value = credentialsPreferences.getString(KEY_PASSWORD, "");
        return value == null ? "" : value;
    }

    public int getMaxBitRate() {
        return appSettingsPreferences.getInt(KEY_MAX_BIT_RATE, 0);
    }

    public String getLastError() {
        return read(appSettingsPreferences, KEY_LAST_ERROR);
    }

    public boolean hasCredentials() {
        return !getServerUrl().isEmpty() && !getUsername().isEmpty() && !getPassword().isEmpty();
    }

    public void saveCredentials(String serverUrl, String username, String password) {
        credentialsPreferences.edit()
                .putString(KEY_SERVER_URL, normalizeServerUrl(serverUrl))
                .putString(KEY_USERNAME, username == null ? "" : username.trim())
                .putString(KEY_PASSWORD, password == null ? "" : password)
                .apply();
    }

    public void saveMaxBitRate(int maxBitRate) {
        appSettingsPreferences.edit()
                .putInt(KEY_MAX_BIT_RATE, maxBitRate)
                .apply();
    }

    public void saveLastError(String message) {
        appSettingsPreferences.edit()
                .putString(KEY_LAST_ERROR, message == null ? "" : message)
                .apply();
    }

    public void clearLastError() {
        appSettingsPreferences.edit()
                .remove(KEY_LAST_ERROR)
                .apply();
    }

    public void clearCredentials() {
        credentialsPreferences.edit().clear().apply();
    }

    private String read(SharedPreferences preferences, String key) {
        String value = preferences.getString(key, "");
        return value == null ? "" : value.trim();
    }

    private String normalizeServerUrl(String serverUrl) {
        String value = serverUrl == null ? "" : serverUrl.trim();
        if (value.isEmpty() || value.contains("://")) {
            return value;
        }
        return "https://" + value;
    }
}
