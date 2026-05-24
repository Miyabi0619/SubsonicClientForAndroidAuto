package com.miyabi0619.subsonicclientforandroidauto;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "SCAA.MainActivity";
    private static final String BUILD_MARKER = "aa-debug-2026-05-24-1658";

    private SubsonicSettingsStore settingsStore;
    private TextInputLayout serverUrlLayout;
    private TextInputLayout usernameLayout;
    private TextInputLayout passwordLayout;
    private TextInputEditText serverUrlField;
    private TextInputEditText usernameField;
    private TextInputEditText passwordField;
    private MaterialButtonToggleGroup bitrateToggleGroup;
    private TextView lastErrorText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.d(TAG, "onCreate build=" + BUILD_MARKER);
        settingsStore = new SubsonicSettingsStore(this);
        setContentView(R.layout.activity_main);
        bindViews();
        loadSettings();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateLastError();
    }

    private void bindViews() {
        serverUrlLayout = findViewById(R.id.serverUrlLayout);
        usernameLayout = findViewById(R.id.usernameLayout);
        passwordLayout = findViewById(R.id.passwordLayout);
        serverUrlField = findViewById(R.id.serverUrlField);
        usernameField = findViewById(R.id.usernameField);
        passwordField = findViewById(R.id.passwordField);
        bitrateToggleGroup = findViewById(R.id.bitrateToggleGroup);
        TextView buildInfoText = findViewById(R.id.buildInfoText);
        lastErrorText = findViewById(R.id.lastErrorText);
        buildInfoText.setText("Build " + BUILD_MARKER);

        findViewById(R.id.saveButton).setOnClickListener(v -> saveSettings());
        findViewById(R.id.logoutButton).setOnClickListener(v -> clearSettings());
    }

    private void loadSettings() {
        serverUrlField.setText(settingsStore.getServerUrl());
        usernameField.setText(settingsStore.getUsername());
        passwordField.setText(settingsStore.getPassword());
        bitrateToggleGroup.check(buttonIdForBitRate(settingsStore.getMaxBitRate()));
        updateLastError();
    }

    private void saveSettings() {
        clearErrors();
        String serverUrl = textOf(serverUrlField).trim();
        String username = textOf(usernameField).trim();
        String password = textOf(passwordField);

        boolean hasError = false;
        if (serverUrl.isEmpty()) {
            serverUrlLayout.setError("URLを入力してください");
            hasError = true;
        }
        if (username.isEmpty()) {
            usernameLayout.setError("ユーザー名を入力してください");
            hasError = true;
        }
        if (password.isEmpty()) {
            passwordLayout.setError("パスワードを入力してください");
            hasError = true;
        }
        if (hasError) {
            return;
        }

        settingsStore.saveCredentials(serverUrl, username, password);
        settingsStore.saveMaxBitRate(bitRateForButtonId(bitrateToggleGroup.getCheckedButtonId()));
        settingsStore.clearLastError();
        serverUrlField.setText(settingsStore.getServerUrl());
        updateLastError();
        Log.d(TAG, "Saved settings serverUrl=" + settingsStore.getServerUrl() + " username=" + username);
        Toast.makeText(this, "保存しました。Android Autoから開いてください。", Toast.LENGTH_SHORT).show();
    }

    private void clearSettings() {
        settingsStore.clearCredentials();
        Log.d(TAG, "Cleared credentials");
        loadSettings();
        clearErrors();
        Toast.makeText(this, "ログアウトしました", Toast.LENGTH_SHORT).show();
    }

    private void updateLastError() {
        if (lastErrorText == null) {
            return;
        }
        String lastError = settingsStore.getLastError();
        if (lastError.isEmpty()) {
            lastErrorText.setVisibility(View.GONE);
        } else {
            lastErrorText.setText("最後の読み込みエラー: " + lastError);
            lastErrorText.setVisibility(View.VISIBLE);
        }
    }

    private void clearErrors() {
        serverUrlLayout.setError(null);
        usernameLayout.setError(null);
        passwordLayout.setError(null);
    }

    private String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    private int bitRateForButtonId(int buttonId) {
        if (buttonId == R.id.bitrate128Button) {
            return 128;
        }
        if (buttonId == R.id.bitrate192Button) {
            return 192;
        }
        if (buttonId == R.id.bitrate320Button) {
            return 320;
        }
        return 0;
    }

    private int buttonIdForBitRate(int bitRate) {
        if (bitRate == 128) {
            return R.id.bitrate128Button;
        }
        if (bitRate == 192) {
            return R.id.bitrate192Button;
        }
        if (bitRate == 320) {
            return R.id.bitrate320Button;
        }
        return R.id.bitrateOriginalButton;
    }
}
