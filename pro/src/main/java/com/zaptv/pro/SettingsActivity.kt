package com.zaptv.pro

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = (application as App).prefs

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(64, 64, 64, 64)
        }
        fun label(t: String) = TextView(this).apply {
            text = t; setTextColor(Color.WHITE); textSize = 18f; setPadding(0, 24, 0, 8)
        }
        fun field(v: String) = EditText(this).apply {
            setText(v); setTextColor(Color.WHITE); setBackgroundColor(Color.argb(40, 255, 255, 255))
            setPadding(16, 16, 16, 16)
        }

        val title = TextView(this).apply {
            text = "ZapTV Pro — Settings"; setTextColor(Color.WHITE); textSize = 26f; setPadding(0, 0, 0, 24)
        }
        val urlLabel = label("Playlist URL (M3U)")
        val urlField = field(prefs.m3uUrl)
        val devLabel = label("Device name (for server logs)")
        val devField = field(prefs.device)
        val save = Button(this).apply { text = "Save" }

        save.setOnClickListener {
            prefs.m3uUrl = urlField.text.toString()
            prefs.device = devField.text.toString().ifBlank { "thomson" }
            Toast.makeText(this, "Saved. Reopen to reload.", Toast.LENGTH_SHORT).show()
            finish()
        }

        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(title, lp)
        root.addView(urlLabel, lp)
        root.addView(urlField, lp)
        root.addView(devLabel, lp)
        root.addView(devField, lp)
        root.addView(save, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 32 })
        setContentView(root)
        urlField.requestFocus()
    }
}
