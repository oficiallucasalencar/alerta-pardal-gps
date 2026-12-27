package com.alerta.pardal

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

class RadarService : Service() {

    companion object {
        const val CHANNEL_ID = "alerta_pardal_radar_channel"
        const val ALERT_CHANNEL_ID = "alerta_pardal_som_channel"
        const val NOTIF_ID = 1001
        const val ALERT_NOTIF_ID = 1002

        const val ACTION_STATUS = "com.alerta.pardal.ACTION_STATUS"
        const val EXTRA_VELOCIDADE = "velocidade"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_BEARING = "bearing"
        const val EXTRA_TEM_BEARING = "tem_bearing"
        const val EXTRA_TEXTO = "texto"
        const val EXTRA_EM_ALERTA = "em_alerta"
    }

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var ringtoneAlerta: Ringtone? = null
    private var alertaAtivo = false
    private var ultimaVibracaoMs = 0L
    private val intervaloVibracaoMs = 2500L

    // Exemplos iniciais (depois podemos puxar do Firestore)
    private val radares = listOf(
        RadarPonto("Pardal Exemplo 1", -15.6180, -47.6550, 60),
        RadarPonto("Pardal Exemplo 2", -15.7942, -47.8822, 80)
    )

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(resultado: LocationResult) {
            val loc = resultado.lastLocation ?: return
            val velocidadeKmh = (loc.speed * 3.6f).toInt().coerceAtLeast(0)
            processarLocalizacao(loc, velocidadeKmh)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        criarCanaisNotificacao()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notificacao = montarNotificacaoFixa("GPS em segundo plano ativo")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notificacao,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIF_ID, notificacao)
        }

        iniciarGps()
        return START_STICKY
    }

    private fun iniciarGps() {
        val fineOk = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineOk) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1500L)
            .setMinUpdateIntervalMillis(1000L)
            .build()

        fusedLocationClient.removeLocationUpdates(locationCallback)
        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    private fun processarLocalizacao(loc: Location, velocidadeKmh: Int) {
        var radarMaisProximo: RadarPonto? = null
        var menorDistancia = Float.MAX_VALUE

        for (radar in radares) {
            val destino = Location("").apply {
                latitude = radar.lat
                longitude = radar.lon
            }
            val distancia = loc.distanceTo(destino)
            if (distancia < menorDistancia) {
                menorDistancia = distancia
                radarMaisProximo = radar
            }
        }

        val dentroDoRaio = radarMaisProximo != null && menorDistancia <= 500f
        val acimaDoLimite = dentroDoRaio && velocidadeKmh > radarMaisProximo!!.limiteKmh

        val textoStatus = if (dentroDoRaio && radarMaisProximo != null) {
            val metros = menorDistancia.toInt()
            if (acimaDoLimite) {
                "${radarMaisProximo.nome} a ${metros}m (limite ${radarMaisProximo.limiteKmh} km/h) — REDUZA!"
            } else {
                "${radarMaisProximo.nome} a ${metros}m (limite ${radarMaisProximo.limiteKmh} km/h) — Velocidade OK"
            }
        } else {
            "Sem radar num raio de 500m."
        }

        if (acimaDoLimite) {
            iniciarOuManterAlerta(textoStatus)
        } else {
            pararAlertaSonoro()
        }

        val broadcast = Intent(ACTION_STATUS).apply {
            putExtra(EXTRA_VELOCIDADE, velocidadeKmh)
            putExtra(EXTRA_LAT, loc.latitude)
            putExtra(EXTRA_LON, loc.longitude)
            putExtra(EXTRA_BEARING, loc.bearing)
            putExtra(EXTRA_TEM_BEARING, loc.hasBearing())
            putExtra(EXTRA_TEXTO, textoStatus)
            putExtra(EXTRA_EM_ALERTA, acimaDoLimite)
        }
        sendBroadcast(broadcast)
    }

    private fun iniciarOuManterAlerta(mensagem: String) {
        try {
            if (ringtoneAlerta == null) {
                val uriAlarme = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtoneAlerta = RingtoneManager.getRingtone(applicationContext, uriAlarme)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                }
            }
            if (ringtoneAlerta?.isPlaying == false) {
                ringtoneAlerta?.play()
            }
        } catch (_: Exception) {
        }

        // Vibração periódica enquanto continuar acima do limite
        val agora = System.currentTimeMillis()
        if (agora - ultimaVibracaoMs >= intervaloVibracaoMs) {
            ultimaVibracaoMs = agora
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator.vibrate(
                        VibrationEffect.createOneShot(500L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        v.vibrate(VibrationEffect.createOneShot(500L, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        v.vibrate(500L)
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Mostra/atualiza notificação de alerta apenas uma vez por episódio
        if (!alertaAtivo) {
            alertaAtivo = true
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val intentApp = Intent(this, RadarActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                this, 1, intentApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notifAlerta = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("ATENÇÃO: REDUZA A VELOCIDADE!")
                .setContentText(mensagem)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build()
            manager.notify(ALERT_NOTIF_ID, notifAlerta)
        }
    }

    private fun pararAlertaSonoro() {
        try {
            if (ringtoneAlerta?.isPlaying == true) {
                ringtoneAlerta?.stop()
            }
        } catch (_: Exception) {
        }
        ringtoneAlerta = null

        if (alertaAtivo) {
            alertaAtivo = false
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(ALERT_NOTIF_ID)
        }
    }

    private fun montarNotificacaoFixa(texto: String): Notification {
        val intentApp = Intent(this, RadarActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intentApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Alerta Pardal GPS")
            .setContentText(texto)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun criarCanaisNotificacao() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val canalFixo = NotificationChannel(
            CHANNEL_ID,
            "Monitoramento de Radar",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(canalFixo)

        // Som controlado pelo código (Ringtone em loop) para parar na hora ao reduzir
        val canalAlerta = NotificationChannel(
            ALERT_CHANNEL_ID,
            "Alertas Visuais de Pardal",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(canalAlerta)
    }

    override fun onDestroy() {
        pararAlertaSonoro()
        super.onDestroy()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}