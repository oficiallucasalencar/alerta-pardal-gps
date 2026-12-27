package com.alerta.pardal

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

data class RadarPonto(
    val nome: String,
    val lat: Double,
    val lon: Double,
    val limiteKmh: Int
)

class RadarActivity : AppCompatActivity() {

    private lateinit var mapView: MapView
    private lateinit var tvVelocidade: TextView
    private lateinit var tvAlertaRadar: TextView

    private var marcadorCarro: Marker? = null
    private var centralizouInicial = false
    private var receiverRegistrado = false

    private val radares = listOf(
        RadarPonto("Pardal Exemplo 1", -15.6180, -47.6550, 60),
        RadarPonto("Pardal Exemplo 2", -15.7942, -47.8822, 80)
    )

    private val pedirPermissoes = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissoes ->
        val gpsOk = permissoes[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissoes[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (gpsOk) {
            iniciarServicoRadar()
        } else {
            tvAlertaRadar.text = "Permissão de GPS negada. Ative nas configurações."
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != RadarService.ACTION_STATUS) return

            val velocidade = intent.getIntExtra(RadarService.EXTRA_VELOCIDADE, 0)
            val lat = intent.getDoubleExtra(RadarService.EXTRA_LAT, 0.0)
            val lon = intent.getDoubleExtra(RadarService.EXTRA_LON, 0.0)
            val bearing = intent.getFloatExtra(RadarService.EXTRA_BEARING, 0f)
            val temBearing = intent.getBooleanExtra(RadarService.EXTRA_TEM_BEARING, false)
            val texto = intent.getStringExtra(RadarService.EXTRA_TEXTO) ?: "GPS ativo"

            tvVelocidade.text = "$velocidade km/h"
            tvAlertaRadar.text = texto

            if (lat != 0.0 || lon != 0.0) {
                atualizarMapa(lat, lon, bearing, temBearing)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().userAgentValue = packageName
        setContentView(R.layout.activity_radar)

        mapView = findViewById(R.id.mapView)
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(16.5)

        adicionarMarcadoresRadares()

        tvVelocidade = findViewById(R.id.tvVelocidade)
        tvAlertaRadar = findViewById(R.id.tvAlertaRadar)

        val btnSair = findViewById<Button>(R.id.btnSair)
        btnSair.setOnClickListener {
            stopService(Intent(this, RadarService::class.java))
            FirebaseAuth.getInstance().signOut()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }

        solicitarPermissoesEIniciar()
    }

    private fun solicitarPermissoesEIniciar() {
        val permissoes = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissoes.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val gpsOk = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (gpsOk) {
            iniciarServicoRadar()
        } else {
            pedirPermissoes.launch(permissoes.toTypedArray())
        }
    }

    private fun iniciarServicoRadar() {
        tvAlertaRadar.text = "Serviço de radar ativo em segundo plano..."
        val intent = Intent(this, RadarService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun adicionarMarcadoresRadares() {
        for (radar in radares) {
            val marcador = Marker(mapView).apply {
                position = GeoPoint(radar.lat, radar.lon)
                title = "${radar.nome} (${radar.limiteKmh} km/h)"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(marcador)
        }
    }

    private fun atualizarMapa(lat: Double, lon: Double, bearing: Float, temBearing: Boolean) {
        val pontoAtual = GeoPoint(lat, lon)

        if (marcadorCarro == null) {
            marcadorCarro = Marker(mapView).apply {
                title = "Você"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            mapView.overlays.add(marcadorCarro)
        }

        marcadorCarro?.position = pontoAtual
        if (temBearing) {
            marcadorCarro?.rotation = -bearing
        }

        if (!centralizouInicial) {
            mapView.controller.setCenter(pontoAtual)
            centralizouInicial = true
        } else {
            mapView.controller.animateTo(pontoAtual)
        }

        mapView.invalidate()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
        if (!receiverRegistrado) {
            val filter = IntentFilter(RadarService.ACTION_STATUS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(statusReceiver, filter)
            }
            receiverRegistrado = true
        }
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
        if (receiverRegistrado) {
            unregisterReceiver(statusReceiver)
            receiverRegistrado = false
        }
    }
}