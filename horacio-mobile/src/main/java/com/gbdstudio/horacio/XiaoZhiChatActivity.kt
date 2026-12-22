package com.gbdstudio.horacio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.VideoView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.delay

private data class VoiceBubble(val id: String, val mine: Boolean, val text: String)

class XiaoZhiChatActivity : ComponentActivity() {
    private lateinit var voice: XiaoZhiVoiceClient
    private var code by mutableStateOf("")
    private var activated by mutableStateOf(false)
    private var confirmed by mutableStateOf(false)
    private var phase by mutableStateOf("DISCONNECTED")
    private var automatic by mutableStateOf(false)
    private var settings by mutableStateOf(false)
    private var showChat by mutableStateOf(false)
    private var emotion by mutableStateOf("neutral")
    private var avatarAwake by mutableStateOf(false)
    private var mouthLevel by mutableIntStateOf(0)
    private var typingAvatarVideo: VideoView? = null
    private var problem by mutableStateOf<String?>(null)
    private var gatewayConfigured by mutableStateOf(false)
    private var centralGatewayConfigured by mutableStateOf(false)
    private val turns = mutableStateListOf<VoiceBubble>()
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && ::voice.isInitialized) toggleBackgroundVoice()
        else { problem = "Permita o microfone para conversar por voz."; avatarAwake = false }
    }
    private fun beginVoice() {
        if (!::voice.isInitialized) { problem = "Não consegui abrir a conexão."; return }
        if (!activated || !confirmed) { settings = true; return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) toggleBackgroundVoice()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* FGS also appears in Android active apps if denied. */ }
    private var photoAttached by mutableStateOf(false)
    private val photoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && ::voice.isInitialized) voice.attachPhoto(uri)
    }
    private fun toggleBackgroundVoice() {
        if (automatic) { voice.sleep(); stopService(Intent(this, HoracioVoiceService::class.java)); return }
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        runCatching { ContextCompat.startForegroundService(this, Intent(this, HoracioVoiceService::class.java)) }
            .onFailure { problem = "Não consegui manter a conversa em segundo plano." }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            voice = VoiceRuntime.get(this)
            VoiceRuntime.observe(this) { event -> runOnUiThread {
                when (event.type) {
                    "state" -> {
                        phase = event.value
                        avatarAwake = avatarAwakeAfterVoiceEvent(avatarAwake, event.type, event.value)
                    }
                    "mode" -> {
                        automatic = event.value == "on"
                        avatarAwake = avatarAwakeAfterVoiceEvent(avatarAwake, event.type, event.value)
                    }
                    "enrollment" -> { code = event.value; activated = event.activated }
                    "profile" -> confirmed = event.value == "confirmed"
                    "emotion" -> emotion = if (event.value == "laughing") "happy" else event.value
                    "notice" -> if (event.value.startsWith("Não ")) problem = event.value
                    "gateway_configured" -> { gatewayConfigured = true; problem = "Gateway próprio do Horácio salvo com proteção local. Reconecte para carregar as ferramentas de busca e tutor." }
                    "gateway_error" -> problem = event.value
                    "central_gateway_configured" -> { centralGatewayConfigured = true; problem = "Configuração da Central salva. Ative o Tailscale e reconecte o Horácio para carregar a base compartilhada e o diário privado." }
                    "central_gateway_error" -> problem = event.value
                    "memory_auto_saved" -> Toast.makeText(this@XiaoZhiChatActivity, "Um detalhe duradouro foi salvo na memória privada.", Toast.LENGTH_SHORT).show()
                    "photo" -> photoAttached = event.value == "prepared"
                    "user", "assistant" -> {
                        val mine = event.type == "user"
                        val id = "${event.turn}:${event.type}"
                        val index = turns.indexOfFirst { it.id == id }
                        if (index < 0) turns += VoiceBubble(id, mine, event.value)
                        else turns[index] = turns[index].copy(text = if (mine) event.value else turns[index].text.trimEnd() + " " + event.value)
                        while (turns.size > 60) turns.removeAt(0)
                    }
                }
            } }
            voice.status()
            gatewayConfigured = voice.gatewayConfigured()
            centralGatewayConfigured = voice.centralGatewayConfigured()
        }.onFailure { problem = "Não consegui abrir seu cadastro. Nenhum dado foi substituído." }
        setContent { Companion() }
    }
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable private fun Companion() {
        val bg = Color.Black; val surface = Color(0xFF1D282B); val accent = Color(0xFF65DAC5)
        val list = rememberLazyListState()
        var input by remember { mutableStateOf("") }
        var gatewayUrlInput by remember { mutableStateOf("") }
        var gatewayTokenInput by remember { mutableStateOf("") }
        var centralGatewayUrlInput by remember { mutableStateOf("") }
        var centralGatewayTokenInput by remember { mutableStateOf("") }
        LaunchedEffect(settings) {
            if (settings && ::voice.isInitialized) {
                gatewayUrlInput = voice.gatewayUrl()
                gatewayTokenInput = ""
                centralGatewayUrlInput = voice.centralGatewayUrl()
                centralGatewayTokenInput = ""
            }
        }
        var eyesClosed by remember { mutableStateOf(false) }
        LaunchedEffect(turns.size, turns.lastOrNull()?.text?.length) {
            if (showChat && turns.isNotEmpty()) list.animateScrollToItem(turns.lastIndex)
        }
        MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = surface)) {
            Column(Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
                if (showChat) {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(turns, key = { it.id }) { bubble ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (bubble.mine) Arrangement.End else Arrangement.Start) {
                                Text(bubble.text, fontSize = 16.sp, lineHeight = 23.sp,
                                    modifier = Modifier.widthIn(max = 310.dp).background(
                                        if (bubble.mine) Color(0xFF17544C) else surface,
                                        RoundedCornerShape(18.dp)).padding(14.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(input, { input = it }, Modifier.weight(1f),
                            placeholder = { Text("Mensagem") }, shape = RoundedCornerShape(24.dp),
                            maxLines = 4, enabled = !automatic && phase !in listOf("THINKING", "SPEAKING", "CONNECTING"))
                        if (input.isNotBlank()) TextButton(onClick = {
                            if (!activated || !confirmed) settings = true
                            else if (!voice.textInputSupported()) problem = "O servidor atual recusou mensagens escritas por este canal. Sua mensagem não foi enviada."
                            else { val text = input; input = ""; voice.sendText(text) }
                        }, enabled = !automatic && phase !in listOf("THINKING", "SPEAKING", "CONNECTING")) { Text("Enviar") }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().combinedClickable(
                        onClick = {}, onLongClick = { settings = true }), contentAlignment = Alignment.Center) {
                        val statusLabel = when (phase) {
                            "CONNECTING" -> "Conectando..."
                            "THINKING" -> "Pensando..."
                            "LISTENING" -> "Ouvindo..."
                            "DISCONNECTED" -> "Desconectado"
                            "ERROR" -> "Falha na conexão"
                            else -> null
                        }
                        val spinning = phase == "CONNECTING" || phase == "THINKING"
                        val rotation by rememberInfiniteTransition(label = "status rotation")
                            .animateFloat(0f, 360f, infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "status angle")
                        val shouldAnimateTyping = rememberUpdatedState(!avatarAwake)
                        AndroidView(
                            factory = { context ->
                                VideoView(context).apply {
                                    typingAvatarVideo = this
                                    setVideoURI(Uri.parse("android.resource://${packageName}/${R.raw.horacio_typing}"))
                                    setOnPreparedListener { player ->
                                        player.isLooping = true
                                        player.setVolume(0f, 0f)
                                        if (shouldAnimateTyping.value) start()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                            update = { video ->
                                video.visibility = if (avatarAwake) View.INVISIBLE else View.VISIBLE
                                if (avatarAwake) video.pause() else if (!video.isPlaying) video.start()
                            },
                            onRelease = {
                                it.stopPlayback()
                                if (typingAvatarVideo === it) typingAvatarVideo = null
                            }
                        )
                        if (avatarAwake) {
                            val sprite = when (mouthLevel) {
                                2 -> R.drawable.horacio_desk_wide
                                1 -> R.drawable.horacio_desk_talk
                                else -> R.drawable.horacio_desk_closed
                            }
                            Image(painter = painterResource(sprite),
                                contentDescription = "Horácio na mesa; boca sincronizada com o áudio reproduzido",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)
                                    .semantics { contentDescription = "Horácio, a tartaruga de óculos, em conversa" })
                            if (eyesClosed) {
                                Image(painter = painterResource(R.drawable.horacio_eyes_closed),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp))
                            }
                        }
                        if (!showChat && statusLabel != null) {
                            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Image(painter = painterResource(R.drawable.horacio_emblem),
                                    contentDescription = null, contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(42.dp).graphicsLayer { rotationZ = if (spinning) rotation else 0f }
                                        .background(Color(0xCC10202C), CircleShape).padding(7.dp))
                                Text(statusLabel, color = Color.White, fontSize = 13.sp,
                                    modifier = Modifier.background(Color(0xCC10202C), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        if (::voice.isInitialized && (automatic || phase in listOf("SPEAKING", "THINKING", "LISTENING", "CONNECTING"))) {
                            avatarAwake = false
                            mouthLevel = 0
                            voice.sleep()
                        } else {
                            avatarAwake = true
                            beginVoice()
                        }
                    }, modifier = Modifier.weight(1f).height(54.dp).semantics {
                        contentDescription = if (automatic) "Encerrar conversa por voz" else "Iniciar conversa por voz"
                        stateDescription = if (automatic) "Conversa ligada" else "Conversa desligada"
                    }, colors = ButtonDefaults.buttonColors(
                        containerColor = if (automatic) Color(0xFFFFCF66) else Color(0xFF1752A6),
                        contentColor = if (automatic) Color.Black else Color.White),
                        contentPadding = PaddingValues(0.dp)) {
                        HoracioControlIcon(if (automatic) "stop" else "microphone", if (automatic) Color.Black else Color.White)
                    }
                    Button(onClick = { showChat = !showChat }, modifier = Modifier.weight(1f).height(54.dp).semantics {
                        contentDescription = if (showChat) "Voltar ao avatar" else "Abrir conversa escrita"
                        stateDescription = if (showChat) "Transcrição aberta" else "Transcrição fechada"
                    }, colors = ButtonDefaults.buttonColors(containerColor = surface, contentColor = Color.White),
                        contentPadding = PaddingValues(0.dp)) {
                        HoracioControlIcon(if (showChat) "avatar" else "chat", Color.White)
                    }
                    Button(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.weight(1f).height(54.dp).semantics {
                        contentDescription = if (photoAttached) "Anexar outra foto; há uma foto preparada" else "Anexar foto"
                        stateDescription = if (photoAttached) "Foto preparada" else "Nenhuma foto preparada"
                    }, colors = ButtonDefaults.buttonColors(containerColor = surface, contentColor = Color.White),
                        contentPadding = PaddingValues(0.dp)) {
                        HoracioControlIcon(if (photoAttached) "photo_ready" else "photo", Color.White)
                    }
                }
            }
            if (problem != null) AlertDialog(onDismissRequest = { problem = null },
                text = { Text(problem.orEmpty()) }, confirmButton = { TextButton(onClick = { problem = null }) { Text("OK") } })
            if (settings) ModalBottomSheet(onDismissRequest = { settings = false }, containerColor = surface) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (activated && confirmed) "Horácio está vinculado." else "Vincule este app no console, dentro do agente Horácio.")
                    if (code.isNotBlank() && !activated) Text("Código: $code", fontSize = 26.sp)
                    Row {
                        TextButton(onClick = { if (::voice.isInitialized) voice.enroll() }) { Text("Atualizar vínculo") }
                        TextButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://xiaozhi.me/console/agents"))) }) { Text("Abrir console") }
                    }
                    if (!confirmed) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(confirmed, { confirmed = it; if (::voice.isInitialized) voice.confirmProfile(it) })
                        Text("Associei este app ao agente Horácio.")
                    }
                    TextButton(onClick = { startActivity(Intent(this@XiaoZhiChatActivity, XiaoZhiVoiceActivity::class.java)); settings = false }) { Text("Controles manuais") }
                    Text("Este Horácio usa sua própria conta XiaoZhi. A conexão opcional com a Central dá acesso apenas à base compartilhada e ao diário privado do Horácio; não libera o Guardian nem os comandos offline do Preguinho.")
                    HorizontalDivider()
                    Text("Pesquisa e tutor independentes")
                    Text(if (gatewayConfigured) "Gateway do Horácio configurado." else "Ainda não configurado. A memória local do Horácio funciona sem isso.", color = Color.LightGray)
                    OutlinedTextField(gatewayUrlInput, { gatewayUrlInput = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Endereço HTTPS do Worker Horácio") }, singleLine = true)
                    OutlinedTextField(gatewayTokenInput, { gatewayTokenInput = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Token privado do Horácio") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    Text("O token fica criptografado no aparelho. Para manter o token atual e trocar somente o endereço, deixe o campo vazio. As chaves do buscador e do tutor ficam somente no Worker.", color = Color.LightGray, fontSize = 13.sp)
                    TextButton(onClick = {
                        if (::voice.isInitialized) {
                            voice.configureGateway(gatewayUrlInput, gatewayTokenInput)
                            gatewayTokenInput = ""
                        }
                    }, enabled = gatewayUrlInput.isNotBlank() && (gatewayTokenInput.isNotBlank() || gatewayConfigured)) { Text("Salvar gateway") }
                    HorizontalDivider()
                    Text("Central Lilo — base compartilhada e diário privado")
                    Text(if (centralGatewayConfigured) "Conexão da Central configurada." else "Não configurada. O Xiaomi precisa estar conectado à mesma rede Tailscale da Central.", color = Color.LightGray)
                    OutlinedTextField(centralGatewayUrlInput, { centralGatewayUrlInput = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Endereço privado da Central") }, singleLine = true)
                    OutlinedTextField(centralGatewayTokenInput, { centralGatewayTokenInput = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Token da Central Lilo") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    Text("O token é guardado criptografado no Xiaomi. O tráfego passa pela rede privada Tailscale; o banco não fica público.", color = Color.LightGray, fontSize = 13.sp)
                    TextButton(onClick = {
                        if (::voice.isInitialized) {
                            voice.configureCentralGateway(centralGatewayUrlInput, centralGatewayTokenInput)
                            centralGatewayTokenInput = ""
                        }
                    }, enabled = centralGatewayUrlInput.isNotBlank() && (centralGatewayTokenInput.isNotBlank() || centralGatewayConfigured)) { Text("Conectar à Central Lilo") }
                    Spacer(Modifier.height(20.dp))
                }
            }
            LaunchedEffect(phase, avatarAwake, showChat) {
                if (!showChat && avatarAwake && phase == "SPEAKING" && ::voice.isInitialized) {
                    while (true) {
                        mouthLevel = voice.avatarMouthLevel().coerceIn(0, 2)
                        delay(45)
                    }
                } else mouthLevel = 0
            }
            LaunchedEffect(avatarAwake, showChat) {
                eyesClosed = false
                if (avatarAwake && !showChat) {
                    var blinkIndex = 0
                    while (true) {
                        delay(AvatarBlinkTiming.intervalAfter(blinkIndex++))
                        eyesClosed = true
                        delay(AvatarBlinkTiming.CLOSED_DURATION_MS)
                        eyesClosed = false
                    }
                }
            }
        }
    }
    @Composable private fun HoracioControlIcon(kind: String, color: Color) {
        Canvas(Modifier.size(26.dp)) {
            val w = size.width; val h = size.height
            val stroke = Stroke(w * .09f)
            when (kind) {
                "stop" -> drawRoundRect(color, Offset(w * .2f, h * .2f), Size(w * .6f, h * .6f), CornerRadius(w * .08f))
                "microphone" -> {
                    drawRoundRect(color, Offset(w * .35f, h * .05f), Size(w * .3f, h * .55f), CornerRadius(w * .15f), style = stroke)
                    drawArc(color, 0f, 180f, false, Offset(w * .2f, h * .28f), Size(w * .6f, h * .5f), style = stroke)
                    drawLine(color, Offset(w * .5f, h * .77f), Offset(w * .5f, h * .94f), stroke.width)
                    drawLine(color, Offset(w * .3f, h * .94f), Offset(w * .7f, h * .94f), stroke.width)
                }
                "photo", "photo_ready" -> {
                    drawRoundRect(color, Offset(w * .08f, h * .22f), Size(w * .84f, h * .62f), CornerRadius(w * .1f), style = stroke)
                    drawRoundRect(color, Offset(w * .25f, h * .1f), Size(w * .27f, h * .18f), CornerRadius(w * .04f))
                    drawCircle(color, w * .19f, Offset(w * .5f, h * .53f), style = stroke)
                    if (kind == "photo_ready") {
                        drawLine(color, Offset(w * .7f, h * .7f), Offset(w * .8f, h * .8f), stroke.width)
                        drawLine(color, Offset(w * .8f, h * .8f), Offset(w * .96f, h * .58f), stroke.width)
                    }
                }
                "chat" -> {
                    drawRoundRect(color, Offset(w * .08f, h * .13f), Size(w * .78f, h * .58f), CornerRadius(w * .12f), style = stroke)
                    drawLine(color, Offset(w * .25f, h * .71f), Offset(w * .17f, h * .88f), stroke.width)
                    drawRoundRect(color, Offset(w * .3f, h * .3f), Size(w * .62f, h * .58f), CornerRadius(w * .12f), style = stroke)
                }
                else -> {
                    drawRoundRect(color, Offset(w * .1f, h * .08f), Size(w * .8f, h * .84f), CornerRadius(w * .13f), style = stroke)
                    drawCircle(color, w * .1f, Offset(w * .35f, h * .42f))
                    drawCircle(color, w * .1f, Offset(w * .65f, h * .42f))
                    drawArc(color, 20f, 140f, false, Offset(w * .32f, h * .45f), Size(w * .36f, h * .28f), style = stroke)
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        if (::voice.isInitialized) voice.prepare()
        if (!avatarAwake && !showChat) typingAvatarVideo?.start()
    }
    override fun onStop() {
        typingAvatarVideo?.pause()
        if (::voice.isInitialized && !VoiceRuntime.foreground) voice.sleep()
        super.onStop()
    }
    override fun onDestroy() { VoiceRuntime.remove(this); super.onDestroy() }
}
