package com.fornalha.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** Tela exigida pelo Health Connect que explica por que o app lê dados de saúde. */
class RationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = TextView(this)
        t.setPadding(48, 96, 48, 48)
        t.textSize = 18f
        t.setTextColor(0xFFFFF3E6.toInt())
        t.setBackgroundColor(0xFF120605.toInt())
        t.text = "O Fornalha lê passos, sono e calorias do Health Connect só para mostrar no próprio app, " +
            "na aba Corpo. Os dados ficam no seu celular e não são enviados para nenhum servidor."
        setContentView(t)
    }
}
