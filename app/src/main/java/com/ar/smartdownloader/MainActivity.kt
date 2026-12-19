package com.ar.smartdownloader

import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val linkInput = EditText(this).apply {
            hint = "Video ya audio ka link paste karein"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val status = TextView(this).apply {
            text = "Abhi koi link nahi diya gaya"
            textSize = 16f
            setPadding(0, 32, 0, 0)
        }

        val button = Button(this).apply {
            text = "Download"
            setOnClickListener {
                val link = linkInput.text.toString().trim()
                status.text = if (link.isEmpty()) {
                    "Pehle link paste karein"
                } else {
                    "Link mila: $link\n(Download engine agle step mein judega)"
                }
            }
        }

        layout.addView(linkInput)
        layout.addView(button)
        layout.addView(status)
        setContentView(layout)
    }
}
