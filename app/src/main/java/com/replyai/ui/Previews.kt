package com.replyai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.replyai.domain.model.Contact
import com.replyai.ui.components.*
import com.replyai.ui.screens.ChatBubble
import com.replyai.ui.screens.ContactRow
import com.replyai.ui.theme.RA
import com.replyai.ui.theme.ReplyAITheme

/*
 * Datos de ejemplo SOLO para las vistas previas de Android Studio (no se usan en la app).
 * Permiten revisar el diseño sin conexión a WhatsApp ni a un proveedor de IA.
 */
private object SampleData {
    val contacts = listOf(
        Contact("18095550142@s.whatsapp.net", "Ana P.", "Ana", "18095550142", null, false, false),
        Contact("18295550193@s.whatsapp.net", null, "Luisa", "18295550193", null, false, false),
        Contact("99887766@lid", null, "Marcos R.", null, null, true, false)
    )
}

@Preview(showBackground = true, widthDp = 390)
@Composable
private fun ComponentsPreview() = ReplyAITheme("light") {
    Column(Modifier.background(RA.c.background).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("128", "Respondidos hoy", RA.c.blueText, Modifier.weight(1f))
            StatTile("3 h", "Tiempo ahorrado", RA.c.greenText, Modifier.weight(1f))
            StatTile("1.2 s", "Respuesta media", RA.c.orangeText, Modifier.weight(1f))
        }
        SampleData.contacts.forEach { ContactRow(it) }
        ChatBubble("¿Tienen disponible para mañana?", fromMe = false)
        ChatBubble("¡Hola, Ana! Sí, mañana hay cupo desde las 9:00. ¿Te reservo un horario?", fromMe = true)
        PrimaryButton("Revisar 3 borradores pendientes", onClick = {})
        OutlineButton("Volver a sincronizar", onClick = {})
    }
}

@Preview(showBackground = true, widthDp = 390)
@Composable
private fun MasterSwitchPreview() = ReplyAITheme("dark") {
    Row(Modifier.background(RA.c.background).padding(20.dp)) {
        MasterSwitch(on = true, onToggle = {})
        MasterSwitch(on = false, onToggle = {})
    }
}
