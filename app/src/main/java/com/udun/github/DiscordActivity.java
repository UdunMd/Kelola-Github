package com.udun.github;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Login Discord lewat OAuth2 + PKCE (tanpa client secret).
 * Token hanya dipakai sekali untuk membaca profil, tidak disimpan.
 */
public class DiscordActivity extends ToolActivity {

    private static final String CLIENT_ID = "1585020913936638197";
    private static final String REDIRECT = "discord-" + CLIENT_ID + ":/authorize/callback";

    @Override
    protected String title() {
        return "DISCORD";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (content != null && savedInstanceState == null) handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("discord", MODE_PRIVATE);
    }

    @Override
    protected void build() {
        String name = prefs().getString("name", "");
        subtitle.setText(name.isEmpty() ? "Belum login" : "Login sebagai " + name);
        if (name.isEmpty()) {
            content.addView(buttonRow(button("LOGIN DENGAN DISCORD", true, this::login)));
        } else {
            content.addView(buttonRow(button("KELUAR DARI DISCORD", false, () -> {
                prefs().edit().clear().apply();
                rebuild();
            })));
        }
    }

    private void rebuild() {
        content.removeAllViews();
        build();
    }

    private static String b64(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String random() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return b64(bytes);
    }

    private void login() {
        try {
            String verifier = random();
            String state = random();
            prefs().edit().putString("verifier", verifier).putString("state", state).apply();
            String challenge = b64(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
            Uri uri = Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
                    .appendQueryParameter("client_id", CLIENT_ID)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("redirect_uri", REDIRECT)
                    .appendQueryParameter("scope", "identify")
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .build();
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            toast("Gagal membuka login Discord: " + e.getMessage());
        }
    }

    private void handle(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        if (uri == null || !("discord-" + CLIENT_ID).equals(uri.getScheme())) return;
        intent.setData(null);
        String state = prefs().getString("state", "");
        String verifier = prefs().getString("verifier", "");
        if (state.isEmpty() || !state.equals(uri.getQueryParameter("state"))) {
            toast("Login Discord ditolak: state tidak cocok");
            return;
        }
        prefs().edit().remove("state").remove("verifier").apply();
        String code = uri.getQueryParameter("code");
        if (code == null) {
            toast("Login Discord dibatalkan");
            return;
        }
        subtitle.setText("Sedang login...");
        new Thread(() -> {
            try {
                String form = "grant_type=authorization_code&client_id=" + CLIENT_ID
                        + "&code=" + Uri.encode(code)
                        + "&redirect_uri=" + Uri.encode(REDIRECT)
                        + "&code_verifier=" + Uri.encode(verifier);
                String token = request("https://discord.com/api/oauth2/token", form, null)
                        .getString("access_token");
                JSONObject me = request("https://discord.com/api/users/@me", null, token);
                prefs().edit().putString("name", me.getString("username")).apply();
                runOnUiThread(this::rebuild);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    rebuild();
                    toast("Login Discord gagal: " + e.getMessage());
                });
            }
        }).start();
    }

    private static JSONObject request(String url, String form, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "DiscordBot (https://udun.my.id, 1.0)");
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (form != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(form.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = c.getResponseCode();
            if (status >= 300) throw new Exception("HTTP " + status);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) body.write(buf, 0, n);
            }
            return new JSONObject(body.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
