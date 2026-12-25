package com.replyai.ui.components

import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.replyai.ui.theme.RA

/** Tarjeta blanca con esquinas de 20 dp y sombra suave por capas, como en la maqueta. */
@Composable
fun RCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    padding: PaddingValues = PaddingValues(16.dp),
    border: BorderStroke? = null,
    color: Color = RA.c.surface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .shadow(if (RA.c.isDark) 0.dp else 10.dp, shape, ambientColor = RA.c.shadow, spotColor = RA.c.shadow)
            .clip(shape)
            .background(color)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content
    )
}

enum class ChipKind { GREEN, ORANGE, BLUE, RED, NEUTRAL }

@Composable
fun StatusChip(text: String, kind: ChipKind, modifier: Modifier = Modifier, dot: Boolean = false) {
    val (bg, fg) = when (kind) {
        ChipKind.GREEN -> RA.c.greenSoft to RA.c.greenText
        ChipKind.ORANGE -> RA.c.orangeSoft to RA.c.orangeText
        ChipKind.BLUE -> RA.c.blueSoft to RA.c.blueText
        ChipKind.RED -> RA.c.dangerSoft to RA.c.danger
        ChipKind.NEUTRAL -> RA.c.surfaceAlt to RA.c.textMuted
    }
    Text(
        text = if (dot) "● $text" else text,
        color = fg,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(99.dp)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/** Botón de acción principal (naranja, reservado para CTAs) con microinteracción al pulsar. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 52.dp,
    color: Color = RA.c.orange,
    icon: ImageVector? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "press")
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interaction,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = RA.c.onAccent, disabledContainerColor = color.copy(alpha = 0.45f), disabledContentColor = RA.c.onAccent.copy(alpha = 0.6f)),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
        modifier = modifier.height(height).scale(scale).fillMaxWidth()
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = RA.c.onAccent)
        } else {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    color: Color = RA.c.primary,
    textColor: Color = RA.c.primaryStrong,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, if (enabled) color else color.copy(alpha = 0.4f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = RA.c.surface, contentColor = textColor),
        modifier = modifier.height(height).fillMaxWidth()
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Barra de pasos del onboarding: completados en verde, actual en azul. */
@Composable
fun StepBar(current: Int, total: Int = 4) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(total) { i ->
                val color by animateColorAsState(
                    when {
                        i < current -> RA.c.green
                        i == current -> RA.c.primary
                        else -> RA.c.border
                    }, label = "step"
                )
                Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(9.dp)).background(color))
            }
        }
        Text("Paso ${current + 1} de $total", color = RA.c.blueText, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun Avatar(name: String, photo: String?, size: Dp = 42.dp, square: Boolean = false) {
    val shape = if (square) RoundedCornerShape(12.dp) else CircleShape
    Box(
        Modifier.size(size).clip(shape).background(RA.c.sky.copy(alpha = if (RA.c.isDark) 0.35f else 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        Text(initials(name), style = MaterialTheme.typography.titleSmall.copy(fontSize = (size.value * 0.32f).sp), color = RA.c.text)
        if (!photo.isNullOrBlank()) {
            AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}

fun initials(name: String): String {
    val parts = name.replace("+", "").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver", tint = RA.c.text)
            }
        }
        Column(Modifier.weight(1f).offset(x = if (onBack != null) (-8).dp else 0.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = RA.c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = RA.c.textMuted)
        }
        trailing()
    }
}

/** Interruptor maestro: círculo grande azul (apagado) → verde con halo animado (encendido). */
@Composable
fun MasterSwitch(on: Boolean, onToggle: () -> Unit, size: Dp = 92.dp) {
    val color by animateColorAsState(if (on) RA.c.green else RA.c.primarySoft, tween(450), label = "master")
    val pulse = rememberInfiniteTransition(label = "halo")
    val halo by pulse.animateFloat(0.85f, 1.12f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h")
    val haloColor = RA.c.green
    Box(
        Modifier
            .size(size + 44.dp)
            .drawBehind {
                if (on) {
                    drawCircle(haloColor.copy(alpha = 0.15f), radius = (size.toPx() / 2 + 22.dp.toPx()) * halo)
                    drawCircle(haloColor.copy(alpha = 0.30f), radius = size.toPx() / 2 + 10.dp.toPx())
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
                .clickable(role = Role.Switch, onClick = onToggle)
                .semantics { contentDescription = if (on) "Desactivar agente" else "Activar agente" },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PowerSettingsNew, null, tint = if (on) RA.c.onAccent else RA.c.primaryStrong, modifier = Modifier.size(size * 0.45f))
        }
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = RA.c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
        }
        Switch(
            checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = RA.c.green, checkedThumbColor = Color.White, uncheckedTrackColor = RA.c.border, uncheckedBorderColor = RA.c.border, uncheckedThumbColor = Color.White)
        )
    }
}

@Composable
fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) RA.c.primary else RA.c.surface, label = "pill")
    Text(
        text,
        color = if (selected) RA.c.onAccent else RA.c.textMuted,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = RA.c.text, modifier = modifier)
}

/** Campo de texto con el estilo de la maqueta (borde azul suave, fondo claro). */
@Composable
fun RTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    minLines: Int = 1,
    maxLines: Int = 1,
    trailing: @Composable (() -> Unit)? = null,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .clip(shape)
            .background(RA.c.surfaceAlt)
            .border(2.dp, RA.c.border, shape)
            .heightIn(min = 46.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = if (maxLines > 1) Alignment.Top else Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            minLines = minLines,
            maxLines = maxLines,
            singleLine = maxLines == 1,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = RA.c.text),
            cursorBrush = SolidColor(RA.c.primary),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted.copy(alpha = 0.7f))
                    inner()
                }
            }
        )
        if (trailing != null) trailing()
    }
}

/** Placeholder con brillo animado mientras cargan modelos o datos. */
@Composable
fun ShimmerBlock(modifier: Modifier = Modifier, height: Dp = 52.dp) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-300f, 900f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "x")
    val base = RA.c.surfaceAlt
    val hi = if (RA.c.isDark) Color(0xFF24344D) else Color.White
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(base, hi, base), start = Offset(x, 0f), end = Offset(x + 300f, 0f)))
    )
}

/** Indicador "escribiendo…" de tres puntos. */
@Composable
fun TypingDots(color: Color = RA.c.textMuted) {
    val t = rememberInfiniteTransition(label = "typing")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = a)))
        }
    }
}

@Composable
fun StatTile(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    RCard(modifier, padding = PaddingValues(14.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, maxLines = 2)
    }
}

@Composable
fun NumberBadge(n: Int, color: Color, textColor: Color) {
    Box(Modifier.size(24.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text("$n", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), color = textColor)
    }
}

@Composable
fun ConfirmDialog(
    title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RA.c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirm, color = if (danger) RA.c.danger else RA.c.primaryStrong, style = MaterialTheme.typography.titleSmall)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = RA.c.textMuted) } }
    )
}

/** Aviso obligatorio sobre el uso del protocolo no oficial de WhatsApp Web. */
@Composable
fun TosNotice(modifier: Modifier = Modifier) {
    RCard(modifier, color = RA.c.orangeSoft, padding = PaddingValues(14.dp)) {
        Text("Uso responsable", style = MaterialTheme.typography.titleSmall, color = RA.c.orangeText)
        Spacer(Modifier.height(4.dp))
        Text(
            "ReplyAI se conecta como dispositivo vinculado mediante el protocolo no oficial de WhatsApp Web. " +
                "La automatización puede ir contra los términos de servicio de WhatsApp y exponer tu número a restricciones o bloqueos. " +
                "Úsala de forma responsable: mantén límites de respuesta y retrasos humanos, y evita envíos masivos.",
            style = MaterialTheme.typography.bodySmall, color = RA.c.orangeText
        )
    }
}
