package com.udun.github;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

/** Panduan singkat cara bikin GitHub token (classic) buat login. */
public class GuideActivity extends BaseActivity {

    /** Halaman "new classic token" dengan HANYA scope yang benar-benar dipakai server (lihat github.js):
     * "repo" buat baca/tulis isi repo, "delete_repo" buat fitur hapus repo permanen.
     * JANGAN tambah scope lain (admin:org, admin:gpg_key, dll) -> itu ga dipakai app ini dan
     * kalau token bocor, kerusakannya jauh lebih luas dari yang perlu. */
    private static final String TOKEN_URL =
            "https://github.com/settings/tokens/new?scopes=repo,delete_repo&description=Kelola%20Github";

    private static final String[] STEPS = {
            "Login ke GitHub",
            "Buka halaman buat token",
            "Isi nama dan masa berlaku",
            "Cek scope",
            "Generate dan salin token",
            "Tempel di Kelola Github",
    };

    private static final String[] STEP_DESCS = {
            "Buka github.com di browser HP, lalu login ke akun kamu.",
            "Tekan tombol BUKA HALAMAN BUAT TOKEN di bawah. Scope yang dipakai app ini (repo, delete_repo) otomatis sudah tercentang.\n" +
                    "Cara manual: foto profil → Settings → Developer settings → Personal access tokens → Tokens (classic) → Generate new token (classic).",
            "Kolom Note isi bebas, misalnya \"Kelola Github\". Pilih Expiration sesuai kebutuhan, atau No expiration biar nggak habis.",
            "Pastikan HANYA \"repo\" dan \"delete_repo\" yang tercentang. JANGAN centang scope lain (admin:org, admin:gpg_key, workflow, dst) - app ini tidak memakainya, dan kalau token bocor, scope ekstra itu cuma memperbesar kerusakan.",
            "Scroll ke paling bawah, tekan Generate token. Token diawali \"ghp_\". Tekan ikon salin di sebelahnya. Token cuma tampil sekali.",
            "Balik ke aplikasi, tempel token di kolom GitHub token, lalu tekan MASUK.",
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_guide);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.openGithubBtn).setOnClickListener(v -> openTokenPage());

        LinearLayout box = findViewById(R.id.steps);
        for (int i = 0; i < STEPS.length; i++) {
            View v = getLayoutInflater().inflate(R.layout.item_step, box, false);
            ((TextView) v.findViewById(R.id.stepNo)).setText(String.format("%02d", i + 1));
            ((TextView) v.findViewById(R.id.stepTitle)).setText(STEPS[i]);
            ((TextView) v.findViewById(R.id.stepDesc)).setText(STEP_DESCS[i]);
            box.addView(v);
        }
    }

    private void openTokenPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TOKEN_URL)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Ga ada browser. Buka github.com/settings/tokens manual.", Toast.LENGTH_LONG).show();
        }
    }
}
