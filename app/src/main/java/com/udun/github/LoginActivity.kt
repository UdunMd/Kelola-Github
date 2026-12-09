package com.udun.github

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText

class LoginActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
        )

        // Mode "tambah akun" (dari menu ganti akun) = tetap tampilkan form walau sudah login.
        val addMode = intent.getBooleanExtra("add", false)

        // Masih punya session yang berlaku -> langsung ke daftar repo.
        if (Api.loggedIn && !addMode) {
            startActivity(Intent(this, ReposActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_login)
        val tokenInput = findViewById<EditText>(R.id.tokenInput)
        val loginBtn = findViewById<Button>(R.id.loginBtn)

        findViewById<Button>(R.id.guideBtn).setOnClickListener {
            startActivity(Intent(this, GuideActivity::class.java))
        }
        findViewById<Button>(R.id.infoBtn).setOnClickListener {
            startActivity(Intent(this, InfoActivity::class.java))
        }

        loginBtn.setOnClickListener {
            if (!Api.serverConfigured) {
                toast("Aplikasi ini tidak valid. Pasang APK resmi.")
                return@setOnClickListener
            }
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) {
                toast("GitHub token wajib diisi")
                return@setOnClickListener
            }
            loginBtn.isEnabled = false
            task(
                onFail = { loginBtn.isEnabled = true },
                work = { Api.login(token) },
                done = {
                    tokenInput.setText("") // token ga disimpan di app
                    // CLEAR_TASK: halaman repo lama (akun sebelumnya) dibuang, dibuka ulang untuk akun baru.
                    startActivity(
                        Intent(this, ReposActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                },
            )
        }
    }
}
