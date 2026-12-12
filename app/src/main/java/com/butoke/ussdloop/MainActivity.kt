package com.butoke.ussdloop

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var codeInput: EditText
    private lateinit var intervalInput: EditText
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private var running = false
    private var waitingForResponse = false
    private var attempts = 0
    private val maxAttempts = 100
    private var intervalSeconds = 60

    private val loopRunnable = Runnable { sendNextUssd() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildInterface()
        updateState("Prêt. Vérifiez le code et le délai avant de démarrer.")
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "USSD LOOP"
            textSize = 28f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 8)
        }
        val subtitle = TextView(this).apply {
            text = "Exécution répétée d'une requête USSD"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
        }
        codeInput = EditText(this).apply {
            hint = "Code USSD"
            setText("*4040*11#")
            textSize = 18f
            setSingleLine(true)
        }
        intervalInput = EditText(this).apply {
            hint = "Intervalle en secondes (minimum 30)"
            setText("60")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        startButton = Button(this).apply {
            text = "DÉMARRER"
            setOnClickListener { startLoop() }
        }
        stopButton = Button(this).apply {
            text = "ARRÊTER"
            isEnabled = false
            setOnClickListener { stopLoop("Arrêt demandé.") }
        }
        statusText = TextView(this).apply {
            textSize = 16f
            setPadding(0, 22, 0, 10)
        }
        countText = TextView(this).apply {
            textSize = 14f
            setPadding(0, 4, 0, 20)
        }
        val note = TextView(this).apply {
            text = "Gardez cette application ouverte. Le téléphone et l'opérateur peuvent limiter les requêtes USSD répétées. Certaines opérations peuvent être payantes."
            textSize = 12f
            setPadding(0, 24, 0, 0)
        }

        listOf(title, subtitle, codeInput, intervalInput, startButton, stopButton, statusText, countText, note).forEach {
            root.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            })
        }
        setContentView(root)
    }

    private fun startLoop() {
        val code = codeInput.text.toString().trim()
        if (!Regex("""\*[0-9*]+#""").matches(code)) {
            Toast.makeText(this, "Entrez un code USSD valide.", Toast.LENGTH_LONG).show()
            return
        }
        val seconds = intervalInput.text.toString().toIntOrNull()
        if (seconds == null || seconds < 30) {
            Toast.makeText(this, "Le délai minimum est de 30 secondes.", Toast.LENGTH_LONG).show()
            return
        }
        intervalSeconds = seconds
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 101)
            return
        }
        attempts = 0
        running = true
        startButton.isEnabled = false
        stopButton.isEnabled = true
        codeInput.isEnabled = false
        intervalInput.isEnabled = false
        updateState("Démarrage…")
        sendNextUssd()
    }

    private fun sendNextUssd() {
        if (!running || waitingForResponse) return
        if (attempts >= maxAttempts) {
            stopLoop("Limite de $maxAttempts tentatives atteinte.")
            return
        }
        val telephony = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        attempts++
        waitingForResponse = true
        updateCount()
        updateState("Envoi de la requête $attempts…")
        try {
            telephony.sendUssdRequest(codeInput.text.toString().trim(), object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(
                    telephonyManager: TelephonyManager,
                    request: String,
                    response: CharSequence
                ) {
                    runOnUiThread {
                        waitingForResponse = false
                        updateState("Réponse : $response")
                        scheduleNext()
                    }
                }

                override fun onReceiveUssdResponseFailed(
                    telephonyManager: TelephonyManager,
                    request: String,
                    failureCode: Int
                ) {
                    runOnUiThread {
                        waitingForResponse = false
                        updateState("Échec USSD (code $failureCode).")
                        scheduleNext()
                    }
                }
            }, handler)
        } catch (e: SecurityException) {
            waitingForResponse = false
            stopLoop("Permission téléphonique refusée.")
        } catch (e: Exception) {
            waitingForResponse = false
            updateState("Erreur Android : ${e.message ?: "requête impossible"}")
            scheduleNext()
        }
    }

    private fun scheduleNext() {
        if (running && attempts < maxAttempts) {
            updateState(statusText.text.toString() + "\nProchaine tentative dans $intervalSeconds s.")
            handler.postDelayed(loopRunnable, intervalSeconds * 1000L)
        } else if (running) {
            stopLoop("Limite de $maxAttempts tentatives atteinte.")
        }
    }

    private fun stopLoop(message: String) {
        running = false
        waitingForResponse = false
        handler.removeCallbacks(loopRunnable)
        startButton.isEnabled = true
        stopButton.isEnabled = false
        codeInput.isEnabled = true
        intervalInput.isEnabled = true
        updateState(message)
    }

    private fun updateState(message: String) {
        statusText.text = "État : $message"
        updateCount()
    }

    private fun updateCount() {
        countText.text = "Tentatives : $attempts / $maxAttempts"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLoop()
        } else if (requestCode == 101) {
            Toast.makeText(this, "L'autorisation téléphonique est nécessaire.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(loopRunnable)
        super.onDestroy()
    }
}
