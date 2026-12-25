package com.replyai.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.LifecycleEventObserver
import com.replyai.domain.model.ProviderStatus
import com.replyai.domain.repository.ProviderRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.service.AgentService
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    providers: ProviderRepository
) : ViewModel() {
    val anyProviderConnected = providers.providers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun finish(then: () -> Unit) = viewModelScope.launch {
        settings.setOnboardingDone(true)
        then()
    }
}

@Composable
fun OnboardingScreen(onFinished: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    BackHandler(enabled = step > 0) { step-- }

    ScrollPage {
        StepBar(step)
        AnimatedContent(
            step, label = "onboarding",
            transitionSpec = { (fadeIn() + slideInHorizontally { it / 8 }) togetherWith fadeOut() }
        ) { s ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (s) {
                    0 -> WelcomeStep(onNext = { step = 1 })
                    1 -> ProviderStep(vm, onNext = { step = 2 })
                    2 -> {
                        val wa: WhatsAppViewModel = hiltViewModel()
                        LaunchedEffect(Unit) { AgentService.start(context) }
                        LinkContent(wa, onLinked = { step = 3 })
                    }
                    else -> {
                        val wa: WhatsAppViewModel = hiltViewModel()
                        SyncContent(wa, onContinue = { vm.finish(onFinished) })
                    }
                }
            }
        }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    val context = LocalContext.current
    var accepted by rememberSaveable { mutableStateOf(false) }
    var notifGranted by remember { mutableStateOf(notificationsGranted(context)) }
    var batteryOk by remember { mutableStateOf(batteryIgnored(context)) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifGranted = it }

    // Al volver de los ajustes del sistema, refrescamos el estado de los permisos.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { notifGranted = notificationsGranted(context); batteryOk = batteryIgnored(context) } }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(RA.c.heroStart, RA.c.heroEnd)))
            .padding(24.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = RA.c.heroText, modifier = Modifier.size(36.dp))
            Text("Bienvenido a ReplyAI", style = MaterialTheme.typography.headlineMedium, color = RA.c.text)
            Text("Tu agente de IA responde a tus clientes de WhatsApp con la información de tu negocio.", style = MaterialTheme.typography.bodyMedium, color = RA.c.heroText)
        }
    }
    SectionLabel("Permisos necesarios")
    PermissionRow(
        Icons.Rounded.Notifications, "Notificaciones",
        "Para mostrar «Agente activo» mientras responde en segundo plano.",
        granted = notifGranted,
        onGrant = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    )
    PermissionRow(
        Icons.Rounded.BatteryChargingFull, "Sin optimización de batería",
        "Evita que Android cierre la conexión con WhatsApp.",
        granted = batteryOk,
        onGrant = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)))
            }.onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    )
    TosNotice()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(accepted, { accepted = it }, colors = CheckboxDefaults.colors(checkedColor = RA.c.green))
        Text("Entiendo los riesgos y usaré la automatización de forma responsable.", style = MaterialTheme.typography.bodySmall, color = RA.c.text)
    }
    PrimaryButton("Comenzar", onClick = onNext, enabled = accepted)
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, detail: String, granted: Boolean, onGrant: () -> Unit) {
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(RA.c.blueSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = RA.c.blueText)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
            }
            if (granted) StatusChip("Listo", ChipKind.GREEN)
            else Box(Modifier.width(96.dp)) { PrimaryButton("Permitir", onClick = onGrant, height = 40.dp, color = RA.c.primary) }
        }
    }
}

@Composable
private fun ProviderStep(vm: OnboardingViewModel, onNext: () -> Unit) {
    val providers by vm.anyProviderConnected.collectAsStateWithLifecycle()
    val connected = providers.any { it.status == ProviderStatus.CONNECTED }
    Text("Conecta un proveedor de IA", style = MaterialTheme.typography.headlineMedium, color = RA.c.text)
    Text("Solo pega tu API key; los modelos se detectan solos. Puedes añadir más proveedores después en «Modelos».", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
    ProvidersList(compact = true)
    PrimaryButton(if (connected) "Continuar" else "Configurar más tarde", onClick = onNext, color = if (connected) RA.c.orange else RA.c.primary)
}

private fun notificationsGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED

fun batteryIgnored(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
