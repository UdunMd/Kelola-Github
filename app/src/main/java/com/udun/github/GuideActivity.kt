package com.udun.github

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Panduan singkat cara bikin GitHub token (classic) buat login. */
class GuideActivity : BaseActivity() {

    private companion object {
        // Halaman "new classic token" dengan HANYA scope yang benar-benar dipakai server (lihat github.js):
        // "repo" buat baca/tulis isi repo, "delete_repo" buat fitur hapus repo permanen.
        // JANGAN tambah scope lain (admin:org, admin:gpg_key, dll) -> itu ga dipakai app ini dan
        // kalau token bocor, kerusakannya jauh lebih luas dari yang perlu.
        const val MINIMAL_SCOPES = "repo,delete_repo"
        const val TOKEN_URL =
            "https://github.com/settings/tokens/new?scopes=$MINIMAL_SCOPES&description=Udun%20Github"

        val STEPS = listOf(
            "Login ke GitHub" to
                "Buka github.com di browser HP, lalu login ke akun kamu.",
            "Buka halaman buat token" to
                "Tekan tombol BUKA HALAMAN BUAT TOKEN di bawah. Scope yang dipakai app ini (repo, delete_repo) otomatis sudah tercentang.\n" +
                "Cara manual: foto profil → Settings → Developer settings → Personal access tokens → Tokens (classic) → Generate new token (classic).",
            "Isi nama dan masa berlaku" to
                "Kolom Note isi bebas, misalnya \"Udun Github\". Pilih Expiration sesuai kebutuhan, atau No expiration biar nggak habis.",
            "Cek scope" to
                "Pastikan HANYA \"repo\" dan \"delete_repo\" yang tercentang. JANGAN centang scope lain (admin:org, admin:gpg_key, workflow, dst) - app ini tidak memakainya, dan kalau token bocor, scope ekstra itu cuma memperbesar kerusakan.",
            "Generate dan salin token" to
                "Scroll ke paling bawah, tekan Generate token. Token diawali \"ghp_\". Tekan ikon salin di sebelahnya. Token cuma tampil sekali.",
            "Tempel di Udun Github" to
                "Balik ke aplikasi, tempel token di kolom GitHub token, lalu tekan MASUK.",
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide)

        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.openGithubBtn).setOnClickListener { openTokenPage() }

        val box = findViewById<LinearLayout>(R.id.steps)
        STEPS.forEachIndexed { i, (title, desc) ->
            val v = layoutInflater.inflate(R.layout.item_step, box, false)
            v.findViewById<TextView>(R.id.stepNo).text = (i + 1).toString().padStart(2, '0')
            v.findViewById<TextView>(R.id.stepTitle).text = title
            v.findViewById<TextView>(R.id.stepDesc).text = desc
            box.addView(v)
        }
    }

    private fun openTokenPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TOKEN_URL)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Ga ada browser. Buka github.com/settings/tokens manual.", Toast.LENGTH_LONG).show()
        }
    }
}
