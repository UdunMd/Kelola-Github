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
        // Halaman "new classic token" dengan SEMUA scope sudah tercentang.
        const val ALL_SCOPES =
            "repo,workflow,write:packages,delete:packages,admin:org,admin:public_key,admin:repo_hook," +
                "admin:org_hook,gist,notifications,user,delete_repo,write:discussion,admin:enterprise," +
                "audit_log,codespace,copilot,project,admin:gpg_key,admin:ssh_signing_key"
        const val TOKEN_URL =
            "https://github.com/settings/tokens/new?scopes=$ALL_SCOPES&description=Udun%20Github"

        val STEPS = listOf(
            "Login ke GitHub" to
                "Buka github.com di browser HP, lalu login ke akun kamu.",
            "Buka halaman buat token" to
                "Tekan tombol BUKA HALAMAN BUAT TOKEN di bawah. Semua scope otomatis sudah tercentang.\n" +
                "Cara manual: foto profil → Settings → Developer settings → Personal access tokens → Tokens (classic) → Generate new token (classic).",
            "Isi nama dan masa berlaku" to
                "Kolom Note isi bebas, misalnya \"Udun Github\". Pilih Expiration sesuai kebutuhan, atau No expiration biar nggak habis.",
            "Cek scope" to
                "Pastikan SEMUA kotak scope tercentang (repo, workflow, packages, admin:org, gist, user, delete_repo, dst) supaya semua fitur aplikasi jalan. Kalau ada yang belum, centang manual.",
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
