package com.udun.github

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText

class LoginActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Masih punya session yang berlaku -> langsung ke daftar repo.
        if (Api.loggedIn) {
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

        loginBtn.setOnClickListener {
            if (!Api.serverConfigured) {
                toast("Server belum diset di Config.kt")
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
                    startActivity(Intent(this, ReposActivity::class.java))
                    finish()
                },
            )
        }
    }
}
