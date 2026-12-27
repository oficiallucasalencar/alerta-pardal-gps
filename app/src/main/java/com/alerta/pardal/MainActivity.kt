package com.alerta.pardal

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore
    private var senhaVisivel = false

    // TROQUE PELO SEU NUMERO: 55 + DDD + NUMERO (sem espacos ou tracos)
    private val whatsappSuporte = "5561994034013"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etSenha = findViewById<EditText>(R.id.etSenha)
        val btnMostrarSenha = findViewById<Button>(R.id.btnMostrarSenha)
        val btnEntrar = findViewById<Button>(R.id.btnEntrar)
        val btnSuporte = findViewById<Button>(R.id.btnSuporte)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)

        // Sessão guardada: se já existir utilizador autenticado, valida logo a licença
        val usuarioAtual = auth.currentUser
        if (usuarioAtual?.email != null) {
            etEmail.setText(usuarioAtual.email)
            tvStatus.text = "A validar sessão guardada..."
            verificarLicenca(usuarioAtual.email!!, tvStatus)
        }

        btnMostrarSenha.setOnClickListener {
            senhaVisivel = !senhaVisivel
            if (senhaVisivel) {
                etSenha.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                btnMostrarSenha.text = "Ocultar"
            } else {
                etSenha.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                btnMostrarSenha.text = "Ver"
            }
            etSenha.setSelection(etSenha.text.length)
        }

        btnSuporte.setOnClickListener {
            val emailDigitado = etEmail.text.toString().trim()
            val msg = Uri.encode("Ola, preciso de suporte com minha licenca do Alerta Pardal GPS. E-mail: $emailDigitado")
            val url = "https://wa.me/$whatsappSuporte?text=$msg"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }

        btnEntrar.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val senha = etSenha.text.toString()

            if (email.isEmpty() || senha.isEmpty()) {
                tvStatus.text = "Preencha o e-mail e a senha."
                return@setOnClickListener
            }

            tvStatus.text = "A verificar..."
            auth.signInWithEmailAndPassword(email, senha)
                .addOnSuccessListener {
                    verificarLicenca(email, tvStatus)
                }
                .addOnFailureListener { erro ->
                    tvStatus.text = "Erro no login: ${erro.message}"
                }
        }
    }

    private fun validadeEstaValida(validadeStr: String): Boolean {
        if (validadeStr.isBlank()) return false
        return try {
            val formato = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
            }
            val dataValidade = formato.parse(validadeStr.trim()) ?: return false
            val hojeStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val hoje = formato.parse(hojeStr) ?: return false
            !dataValidade.before(hoje)
        } catch (_: Exception) {
            false
        }
    }

    private fun abrirRadar() {
        startActivity(Intent(this, RadarActivity::class.java))
        finish()
    }

    private fun verificarLicenca(email: String, tvStatus: TextView) {
        val deviceIdAtual = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ANDROID_ID
        )

        db.collection("licencas")
            .whereEqualTo("email", email)
            .get()
            .addOnSuccessListener { documentos ->
                if (documentos.isEmpty) {
                    auth.signOut()
                    tvStatus.text = "Licença não encontrada para este e-mail."
                    return@addOnSuccessListener
                }

                val doc = documentos.documents[0]
                val ativo = doc.getBoolean("ativo") ?: false
                val validade = doc.getString("validade") ?: ""
                val deviceIdSalvo = doc.getString("device_id") ?: ""

                if (!ativo) {
                    auth.signOut()
                    tvStatus.text = "A sua licença está inativa."
                    return@addOnSuccessListener
                }

                if (!validadeEstaValida(validade)) {
                    auth.signOut()
                    tvStatus.text = "Licença expirada em $validade."
                    return@addOnSuccessListener
                }

                if (deviceIdSalvo.isEmpty()) {
                    db.collection("licencas").document(doc.id)
                        .update("device_id", deviceIdAtual)
                        .addOnSuccessListener {
                            abrirRadar()
                        }
                        .addOnFailureListener {
                            tvStatus.text = "Erro ao vincular aparelho."
                        }
                } else if (deviceIdSalvo == deviceIdAtual) {
                    abrirRadar()
                } else {
                    auth.signOut()
                    tvStatus.text = "Conta já vinculada a outro aparelho."
                }
            }
            .addOnFailureListener { erro ->
                tvStatus.text = "Erro ao consultar licença: ${erro.message}"
            }
    }
}