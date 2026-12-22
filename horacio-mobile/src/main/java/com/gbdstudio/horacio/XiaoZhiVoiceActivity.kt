package com.gbdstudio.horacio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** Optional voice controls for the Horácio app. */
class XiaoZhiVoiceActivity : ComponentActivity() {
    private lateinit var voice: XiaoZhiVoiceClient
    private var status by mutableStateOf("Microfone desligado.")
    private var code by mutableStateOf("")
    private var activated by mutableStateOf(false)
    private var confirmed by mutableStateOf(false)
    private var phase by mutableStateOf("DISCONNECTED")
    private val turns = mutableStateListOf<String>()
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && ::voice.isInitialized) voice.listen() else status = "Permissão de microfone não concedida."
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            voice = XiaoZhiVoiceClient(this) { event -> runOnUiThread {
                when (event.type) {
                    "state" -> { phase = event.value; status = when (phase) {
                        "IDLE" -> "Em espera — microfone desligado."
                        "LISTENING" -> "Ouvindo você. Toque em Enviar fala ao terminar."
                        "SPEAKING" -> "Reproduzindo áudio do XiaoZhi."
                        "THINKING" -> "Aguardando resposta."
                        "CONNECTING" -> "Conectando ao servidor."
                        "ERROR" -> "Falha; microfone desligado."
                        else -> "Desconectado — microfone desligado."
                    } }
                    "enrollment" -> { code = event.value; activated = event.activated }
                    "profile" -> confirmed = event.value == "confirmed"
                    "notice" -> status = event.value
                    "user", "assistant" -> {
                        turns += (if (event.type == "user") "Você: " else "Horácio: ") + event.value
                        while (turns.size > 24) turns.removeAt(0)
                    }
                }
            } }
            voice.status()
        }.onFailure { status = "Não foi possível abrir a identidade protegida. Nenhum cadastro foi substituído." }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF38D8E8))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(18.dp).verticalScroll(rememberScrollState()),
                           verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Horácio — voz XiaoZhi", style = MaterialTheme.typography.titleLarge)
                        Text(status)
                        Text("Este aplicativo tem identidade própria. No console, abra o agente Horácio e vincule este novo dispositivo.")
                        if (code.isNotBlank() && !activated) Text("Código: $code", style = MaterialTheme.typography.headlineMedium)
                        if (activated) Text("Ativado no servidor. Confirme o agente antes de conversar.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { if (::voice.isInitialized) voice.enroll() }, enabled = phase in listOf("DISCONNECTED", "ERROR", "IDLE")) { Text("Atualizar ativação") }
                            TextButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://xiaozhi.me/console/agents"))) }) { Text("Console") }
                        }
                        Row {
                            Checkbox(confirmed, onCheckedChange = { confirmed = it; if (::voice.isInitialized) voice.confirmProfile(it) })
                            Text("Associei este aplicativo ao agente Horácio.", Modifier.padding(top = 8.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { voice.connect() }, enabled = ::voice.isInitialized && activated && confirmed && phase in listOf("IDLE", "ERROR", "DISCONNECTED")) { Text("Conectar") }
                            Button(onClick = {
                                if (ContextCompat.checkSelfPermission(this@XiaoZhiVoiceActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.listen()
                                else microphone.launch(Manifest.permission.RECORD_AUDIO)
                            }, enabled = ::voice.isInitialized && phase == "IDLE") { Text("Gravar") }
                            Button(onClick = { voice.sendInput() }, enabled = ::voice.isInitialized && phase == "LISTENING") { Text("Enviar fala") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { voice.interrupt() }, enabled = ::voice.isInitialized && phase in listOf("LISTENING", "THINKING", "SPEAKING")) { Text("Interromper") }
                            OutlinedButton(onClick = { if (::voice.isInitialized) voice.sleep() }) { Text("Dormir") }
                            TextButton(onClick = { finish() }) { Text("Voltar") }
                        }
                        Text("A captura é manual e para durante a resposta. Sair desta tela fecha a sessão.\n"
                            + "Legendas são temporárias; não são gravadas automaticamente na memória. Após reconectar, o contexto anterior precisa ser confirmado.")
                        turns.forEach { Text(it) }
                    }
                }
            }
        }
    }
    override fun onStop() { if (::voice.isInitialized) voice.sleep(); super.onStop() }
    override fun onDestroy() { if (::voice.isInitialized) voice.dispose(); super.onDestroy() }
}
