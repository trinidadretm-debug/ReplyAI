package com.replyai.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.*
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.WhatsAppRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import com.replyai.waclient.QrRenderer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WhatsAppViewModel @Inject constructor(
    private val whatsApp: WhatsAppRepository,
    chats: ChatRepository
) : ViewModel() {
    val state = whatsApp.connectionState
    val sync = whatsApp.syncProgress
    val account = whatsApp.account
    val contacts = chats.contacts().map { it.sortedBy { c -> c.nameSource.ordinal }.take(60) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pairingCode = MutableStateFlow<String?>(null)
    val pairingError = MutableStateFlow<String?>(null)
    val pairingLoading = MutableStateFlow(false)

    fun connect() = viewModelScope.launch(Dispatchers.IO) { whatsApp.connect() }

    fun requestCode(phone: String) = viewModelScope.launch {
        pairingLoading.value = true
        pairingError.value = null
        whatsApp.requestPairingCode(phone)
            .onSuccess { pairingCode.value = it }
            .onFailure { pairingError.value = it.message ?: "No se pudo generar el código" }
        pairingLoading.value = false
    }

    fun resync() = viewModelScope.launch(Dispatchers.IO) { whatsApp.resync() }
    fun refreshAccount() = viewModelScope.launch(Dispatchers.IO) { whatsApp.refreshAccount() }
}

/** Contenido de "Vincular WhatsApp" (paso 3 del onboarding y pantalla desde Ajustes). */
@Composable
fun LinkContent(vm: WhatsAppViewModel, onLinked: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var phoneMode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.connect() }
    LaunchedEffect(state) {
        if (state is ConnectionState.Scanned || state is ConnectionState.Syncing) onLinked()
        if (state is ConnectionState.Connected) onLinked()
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Vincula tu WhatsApp", style = MaterialTheme.typography.headlineMedium, color = RA.c.text)
        Text(
            if (phoneMode) "Introduce el código en WhatsApp para vincular este dispositivo." else "Escanea el código, igual que en WhatsApp Web.",
            style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted
        )
        AnimatedContent(phoneMode, label = "mode") { phone ->
            if (phone) PhoneLinkCard(vm) else QrCard(state)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val steps = if (phoneMode) listOf(
                "Abre WhatsApp en tu teléfono → Ajustes → Dispositivos vinculados",
                "Toca «Vincular un dispositivo» → «Vincular con número de teléfono»",
                "Escribe el código de 8 caracteres que aparece arriba"
            ) else listOf(
                "Abre WhatsApp en tu teléfono → Ajustes → Dispositivos vinculados",
                "Toca «Vincular un dispositivo»",
                "Escanea este código con la cámara"
            )
            steps.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberBadge(i + 1, RA.c.blueSoft, RA.c.blueText)
                    Text(s, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = RA.c.text)
                }
            }
        }
        LinkStates(state)
        if (state is ConnectionState.LoggedOut) {
            StatusChip("Sesión cerrada desde el teléfono: vuelve a vincular", ChipKind.ORANGE)
        }
        (state as? ConnectionState.Error)?.let { StatusChip(it.message, ChipKind.RED) }
        PrimaryButton(
            text = if (phoneMode) "Vincular con código QR" else "Vincular con número de teléfono",
            icon = if (phoneMode) Icons.Rounded.QrCode2 else Icons.Rounded.Phone,
            onClick = { phoneMode = !phoneMode; if (!phoneMode) vm.connect() }
        )
    }
}

@Composable
private fun QrCard(state: ConnectionState) {
    val qr = state as? ConnectionState.WaitingQr
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(qr?.qrCode) {
        while (true) { now = System.currentTimeMillis(); delay(250) }
    }
    val bitmap = remember(qr?.qrCode) { qr?.qrCode?.takeIf { it.isNotBlank() }?.let { QrRenderer.render(it).asImageBitmap() } }

    RCard(radius = 28.dp, padding = PaddingValues(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .border(4.dp, Brush.linearGradient(listOf(RA.c.primary, RA.c.sky)), RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(androidx.compose.ui.graphics.Color.White)
                    .padding(12.dp)
                    .size(220.dp),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(bitmap, contentDescription = "Código QR de vinculación de WhatsApp", modifier = Modifier.fillMaxSize())
                } else {
                    ShimmerBlock(Modifier.fillMaxSize(), height = 220.dp)
                }
            }
            if (qr != null) {
                val remaining = ((qr.expiresAt - now).coerceAtLeast(0) / 1000f)
                val fraction by animateFloatAsState((qr.expiresAt - now).coerceAtLeast(0).toFloat() / qr.totalMs.coerceAtLeast(1), tween(250), label = "qr")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(9.dp)),
                        color = if (remaining < 5) RA.c.orange else RA.c.green,
                        trackColor = RA.c.blueSoft
                    )
                    Text(
                        if (remaining <= 0.5f) "Renovando…" else "Expira en ${remaining.toInt()} s",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (remaining < 5) RA.c.orangeText else RA.c.greenText
                    )
                }
            } else {
                Text("Generando código seguro…", style = MaterialTheme.typography.labelMedium, color = RA.c.textMuted)
            }
        }
    }
}

@Composable
private fun PhoneLinkCard(vm: WhatsAppViewModel) {
    var phone by rememberSaveable { mutableStateOf("") }
    val code by vm.pairingCode.collectAsStateWithLifecycle()
    val error by vm.pairingError.collectAsStateWithLifecycle()
    val loading by vm.pairingLoading.collectAsStateWithLifecycle()
    RCard(radius = 28.dp, padding = PaddingValues(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tu número con código de país", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
            RTextField(
                value = phone, onValueChange = { phone = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' } },
                placeholder = "+1 809 555 0142", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
            PrimaryButton("Obtener código", onClick = { vm.requestCode(phone) }, enabled = phone.count { it.isDigit() } >= 8, loading = loading, color = RA.c.primary)
            AnimatedVisibility(code != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Código de vinculación", style = MaterialTheme.typography.labelMedium, color = RA.c.textMuted)
                    Text(
                        code.orEmpty(), style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp), color = RA.c.blueText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(RA.c.blueSoft).padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
            error?.let { StatusChip(it, ChipKind.RED) }
        }
    }
}

@Composable
private fun LinkStates(state: ConnectionState) {
    val stage = when (state) {
        is ConnectionState.WaitingQr -> 0
        is ConnectionState.Scanned -> 1
        is ConnectionState.Syncing -> 2
        is ConnectionState.Connected -> 3
        else -> -1
    }
    val labels = listOf("Esperando QR", "Escaneado", "Sincronizando", "Conectado")
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            val color = when {
                i < stage -> RA.c.greenText
                i == stage -> RA.c.blueText
                else -> RA.c.textMuted
            }
            Text((if (i <= stage) "● " else "○ ") + label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

/** Contenido de "Sincronizando chats…" (paso 4 del onboarding y desde Ajustes). */
@Composable
fun SyncContent(vm: WhatsAppViewModel, onContinue: () -> Unit) {
    val sync by vm.sync.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val percent = if (sync.phase == SyncPhase.COMPLETED) 100 else sync.percent
    val animated by animateFloatAsState(percent / 100f, tween(600), label = "sync")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (sync.phase == SyncPhase.COMPLETED) "Chats sincronizados" else "Sincronizando chats…", style = MaterialTheme.typography.headlineMedium, color = RA.c.text)
        Text("Importando tus contactos y mensajes de WhatsApp.", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
        RCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Progreso", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                Text("$percent%", style = MaterialTheme.typography.titleSmall, color = RA.c.greenText)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(9.dp)).background(RA.c.blueSoft)) {
                Box(Modifier.fillMaxWidth(animated).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(Brush.horizontalGradient(listOf(RA.c.primary, RA.c.green))))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Counter("${sync.chats}", "Chats", RA.c.blueText, Modifier.weight(1f))
                Counter("${sync.contacts}", "Contactos", RA.c.greenText, Modifier.weight(1f))
                Counter("${sync.messages}", "Mensajes", RA.c.orangeText, Modifier.weight(1f))
            }
        }
        SectionLabel("Contactos importados")
        if (contacts.isEmpty()) {
            repeat(3) { ShimmerBlock(height = 60.dp) }
        } else {
            contacts.take(30).forEach { ContactRow(it) }
        }
        Text("Nombre mostrado: agenda → perfil → número. El historial antiguo solo incluye lo que tu teléfono envía al vincular.", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
        PrimaryButton("Continuar en segundo plano", onClick = onContinue, height = 50.dp)
        OutlineButton("Volver a sincronizar", onClick = { vm.resync() })
    }
}

@Composable
private fun Counter(value: String, label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(RA.c.surfaceAlt).padding(10.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp), color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
    }
}

@Composable
fun ContactRow(c: Contact) {
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(c.displayName, c.photoUrl, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(c.displayName, style = MaterialTheme.typography.titleSmall, color = RA.c.text, maxLines = 1)
                val detail = when {
                    c.isHiddenNumber -> "Número no disponible" + (c.pushName?.let { " · perfil: $it" } ?: "")
                    !c.agendaName.isNullOrBlank() -> "+${c.phone}" + (c.pushName?.let { " · perfil: $it" } ?: "")
                    !c.pushName.isNullOrBlank() -> "+${c.phone} · sin agenda"
                    else -> "+${c.phone}"
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, maxLines = 1)
            }
            when (c.nameSource) {
                NameSource.AGENDA -> StatusChip("Agenda", ChipKind.BLUE)
                NameSource.PROFILE -> StatusChip("Perfil", ChipKind.ORANGE)
                NameSource.HIDDEN -> StatusChip("Oculto", ChipKind.ORANGE)
                NameSource.NUMBER -> StatusChip("Número", ChipKind.NEUTRAL)
            }
        }
    }
}

@Composable
fun LinkScreen(onBack: () -> Unit, onLinked: () -> Unit, vm: WhatsAppViewModel = hiltViewModel()) {
    ScrollPage {
        ScreenHeader("Vincular WhatsApp", onBack = onBack)
        LinkContent(vm, onLinked)
    }
}

@Composable
fun SyncScreen(onBack: () -> Unit, vm: WhatsAppViewModel = hiltViewModel()) {
    ScrollPage {
        ScreenHeader("Sincronización", onBack = onBack)
        SyncContent(vm, onContinue = onBack)
    }
}

/** Página con scroll, márgenes de la maqueta y espacio para la barra flotante. */
@Composable
fun ScrollPage(bottomBarSpace: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(RA.c.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = if (bottomBarSpace) 100.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}
