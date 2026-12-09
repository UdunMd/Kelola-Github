package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;

import androidx.annotation.Nullable;

public class LoginActivity extends BaseActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Mode "tambah akun" (dari menu ganti akun) = tetap tampilkan form walau sudah login.
        boolean addMode = getIntent() != null && getIntent().getBooleanExtra("add", false);

        // Masih punya session yang berlaku -> langsung ke daftar repo.
        if (Api.loggedIn() && !addMode) {
            startActivity(new Intent(this, ReposActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);
        final EditText tokenInput = findViewById(R.id.tokenInput);
        final Button loginBtn = findViewById(R.id.loginBtn);

        findViewById(R.id.guideBtn).setOnClickListener(v ->
                startActivity(new Intent(this, GuideActivity.class)));
        findViewById(R.id.infoBtn).setOnClickListener(v ->
                startActivity(new Intent(this, InfoActivity.class)));

        loginBtn.setOnClickListener(v -> {
            if (!Api.serverConfigured()) {
                toast("Aplikasi ini tidak valid. Pasang APK resmi.");
                return;
            }
            String token = tokenInput.getText().toString().trim();
            if (token.isEmpty()) {
                toast("GitHub token wajib diisi");
                return;
            }
            loginBtn.setEnabled(false);
            task(true,
                    () -> loginBtn.setEnabled(true),
                    () -> {
                        Api.login(token);
                        return null;
                    },
                    r -> {
                        tokenInput.setText(""); // token ga disimpan di app
                        // CLEAR_TASK: halaman repo lama (akun sebelumnya) dibuang, dibuka ulang untuk akun baru.
                        startActivity(new Intent(this, ReposActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                        finish();
                    });
        });
    }
}
