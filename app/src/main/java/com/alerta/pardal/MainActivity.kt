package com.alerta.pardal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private var ativo = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultados ->
        val gpsLiberado = resultados[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            resultados[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        if (gpsLiberado) {
            alternarEstado(true)
        } else {
            findViewById<TextView>(R.id.tvStatus).text = "Permissao de GPS negada"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnToggle = findViewById<Button>(R.id.btnToggle)
        btnToggle.setOnClickListener {
            if (!ativo) {
                solicitarPermissoesEAtivar()
            } else {
                alternarEstado(false)
            }
        }
    }

    private fun solicitarPermissoesEAtivar() {
        val permissoes = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissoes.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val todasLiberadas = permissoes.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        if (todasLiberadas) {
            alternarEstado(true)
        } else {
            permissionLauncher.launch(permissoes.toTypedArray())
        }
    }

    private fun alternarEstado(ligar: Boolean) {
        ativo = ligar
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val btnToggle = findViewById<Button>(R.id.btnToggle)

        if (ligar) {
            tvStatus.text = "Alerta Ligado"
            btnToggle.text = "DESLIGAR"
        } else {
            tvStatus.text = "Alerta Desligado"
            btnToggle.text = "LIGAR"
        }
    }
}