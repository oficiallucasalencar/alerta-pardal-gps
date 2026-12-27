package com.alerta.pardal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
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

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var mapView: MapView
    private lateinit var tvVelocidade: TextView
    private lateinit var tvAlertaRadar: TextView

    private var marcadorCarro: Marker? = null
    private var centralizouInicial = false

    // Exemplos iniciais (substitua depois pelas coordenadas reais)
    private val radares = listOf(
        RadarPonto("Pardal Exemplo 1", -15.6180, -47.6550, 60),
        RadarPonto("Pardal Exemplo 2", -15.7942, -47.8822, 80)
    )

    private val pedirPermissaoGps = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissoes ->
        val ok = permissoes[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissoes[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) {
            iniciarLeituraGps()
        } else {
            tvAlertaRadar.text = "Permissão de GPS negada. Ative nas definições."
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(resultado: LocationResult) {
            val loc = resultado.lastLocation ?: return
            val velocidadeKmh = (loc.speed * 3.6f).toInt().coerceAtLeast(0)
            tvVelocidade.text = "$velocidadeKmh km/h"
            atualizarMapa(loc)
            verificarRadarProximo(loc, velocidadeKmh)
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

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        tvVelocidade = findViewById(R.id.tvVelocidade)
        tvAlertaRadar = findViewById(R.id.tvAlertaRadar)

        val btnSair = findViewById<Button>(R.id.btnSair)
        btnSair.setOnClickListener {
            FirebaseAuth.getInstance().signOut()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }

        verificarPermissoesEIniciar()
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

    private fun atualizarMapa(loc: Location) {
        val pontoAtual = GeoPoint(loc.latitude, loc.longitude)

        if (marcadorCarro == null) {
            marcadorCarro = Marker(mapView).apply {
                title = "Você"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            mapView.overlays.add(marcadorCarro)
        }

        marcadorCarro?.position = pontoAtual
        if (loc.hasBearing()) {
            marcadorCarro?.rotation = -loc.bearing
        }

        if (!centralizouInicial) {
            mapView.controller.setCenter(pontoAtual)
            centralizouInicial = true
        } else {
            mapView.controller.animateTo(pontoAtual)
        }

        mapView.invalidate()
    }

    private fun verificarPermissoesEIniciar() {
        val fineOk = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineOk) {
            iniciarLeituraGps()
        } else {
            pedirPermissaoGps.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun iniciarLeituraGps() {
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        tvAlertaRadar.text = "GPS ativo. A monitorizar radares..."

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1500L)
            .setMinUpdateIntervalMillis(1000L)
            .build()

        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    private fun verificarRadarProximo(locAtual: Location, velocidadeKmh: Int) {
        var radarMaisProximo: RadarPonto? = null
        var menorDistancia = Float.MAX_VALUE

        for (radar in radares) {
            val destino = Location("").apply {
                latitude = radar.lat
                longitude = radar.lon
            }
            val distancia = locAtual.distanceTo(destino)
            if (distancia < menorDistancia) {
                menorDistancia = distancia
                radarMaisProximo = radar
            }
        }

        if (radarMaisProximo != null && menorDistancia <= 500f) {
            val metros = menorDistancia.toInt()
            val avisoLimite = if (velocidadeKmh > radarMaisProximo.limiteKmh) {
                " — ACIMA DO LIMITE!"
            } else {
                ""
            }
            tvAlertaRadar.text = "${radarMaisProximo.nome} a ${metros}m (limite ${radarMaisProximo.limiteKmh} km/h)$avisoLimite"
        } else {
            tvAlertaRadar.text = "Sem radar num raio de 500m."
        }
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }
}