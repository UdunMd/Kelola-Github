package com.udun.github

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Chat global: satu ruang obrolan buat semua pengguna Udun Github (polling tiap ~2.5 detik). */
class ChatActivity : BaseActivity() {

    private val msgs = ArrayList<ChatMsg>()
    private var lastId = 0L
    private var polling = false
    private var fetching = false
    private val ui = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())

    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var online: TextView
    private lateinit var input: EditText
    private lateinit var send: ImageButton
    private lateinit var adapter: ChatAdapter

    private val tick = object : Runnable {
        override fun run() {
            if (!polling) return
            fetch()
            ui.postDelayed(this, 2500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        setContentView(R.layout.activity_chat)

        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        online = findViewById(R.id.onlineLabel)
        input = findViewById(R.id.input)
        send = findViewById(R.id.sendBtn)
        adapter = ChatAdapter()
        list.adapter = adapter

        findViewById<View>(R.id.backBtn).setOnClickListener { finish() }
        send.setOnClickListener { sendNow() }
    }

    override fun onResume() {
        super.onResume()
        if (!Api.loggedIn) return
        polling = true
        ui.removeCallbacks(tick)
        ui.post(tick)
    }

    override fun onPause() {
        polling = false
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun fetch() {
        if (fetching) return
        fetching = true
        pool.execute {
            try {
                val page = Api.chat(lastId)
                runOnUiThread {
                    fetching = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    online.text = "● ${page.online} online"
                    if (page.messages.isNotEmpty()) {
                        val stick = list.lastVisiblePosition >= msgs.size - 2
                        for (m in page.messages) if (m.id > lastId) { msgs.add(m); lastId = m.id }
                        adapter.notifyDataSetChanged()
                        if (stick) list.setSelection(msgs.size - 1)
                    }
                    empty.visibility = if (msgs.isEmpty()) View.VISIBLE else View.GONE
                }
            } catch (e: Exception) {
                runOnUiThread {
                    fetching = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (e is ApiException && e.authLost) onError(e) // lainnya: diam-diam coba lagi
                }
            }
        }
    }

    private fun sendNow() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        send.isEnabled = false
        task(showBusy = false, onFail = { send.isEnabled = true }, work = { Api.sendChat(text) }, done = {
            send.isEnabled = true
            input.setText("")
            fetch()
        })
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class ChatAdapter : ArrayAdapter<ChatMsg>(this@ChatActivity, 0, msgs) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_chat, parent, false)
            val m = msgs[position]
            val mine = m.user.equals(Api.userLogin, ignoreCase = true)
            val bubble = v.findViewById<LinearLayout>(R.id.bubble)
            val who = v.findViewById<TextView>(R.id.who)
            val text = v.findViewById<TextView>(R.id.text)
            val time = v.findViewById<TextView>(R.id.time)

            who.text = if (mine) "Kamu" else "@${m.user}"
            text.text = m.text
            time.text = clock.format(Date(m.ts))

            val fg = getColor(if (mine) R.color.white else R.color.ink)
            bubble.setBackgroundResource(if (mine) R.drawable.bg_msg_me else R.drawable.bg_msg_other)
            who.setTextColor(if (mine) getColor(R.color.gray) else getColor(R.color.accent))
            text.setTextColor(fg)
            time.setTextColor(if (mine) getColor(R.color.gray) else getColor(R.color.ink_soft))

            (bubble.layoutParams as LinearLayout.LayoutParams).gravity =
                if (mine) Gravity.END else Gravity.START
            bubble.requestLayout()
            return v
        }
    }
}
