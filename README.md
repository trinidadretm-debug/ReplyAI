# ReplyAI

App Android nativa que se vincula a tu WhatsApp **como dispositivo vinculado (igual que WhatsApp Web)**, sincroniza chats y contactos, y responde automáticamente a tus clientes con un agente de IA que consulta tu propia **biblioteca de conocimiento** (PDF, Excel y texto).

> ⚠️ **Uso responsable.** ReplyAI usa el protocolo no oficial de WhatsApp Web (biblioteca [whatsmeow](https://github.com/tulir/whatsmeow)). La automatización puede ir contra los términos de servicio de WhatsApp y exponer tu número a restricciones. Mantén límites de respuesta y retrasos humanos, y evita los envíos masivos.

<p align="center">
  <img src="docs/img/inicio.png" width="190" alt="Inicio: interruptor del agente y actividad de la semana">
  <img src="docs/img/chat.png" width="190" alt="Conversación en la que la IA acuerda una cita">
  <img src="docs/img/citas.png" width="190" alt="Citas registradas y persona responsable">
  <img src="docs/img/biblioteca.png" width="190" alt="Biblioteca con datos del negocio y guías de atención">
</p>

<p align="center"><sub>Capturas de la app con clientes y conversaciones de ejemplo.</sub></p>

---

## Instalación

1. Descarga el APK desde [**Releases**](https://github.com/trinidadretm-debug/ReplyAI/releases) (o [compílalo](#compilar-desde-el-código)) e instálalo en un teléfono con **Android 8.0 (API 26) o superior**. Hace falta activar «Instalar apps de origen desconocido».
2. Abre ReplyAI y completa los **4 pasos del onboarding**:
   1. **Bienvenida y permisos:** notificaciones, sin optimización de batería y aceptación del aviso de uso responsable.
   2. **Proveedor de IA:** pega una API key y pulsa *Verificar*.
   3. **Vincular WhatsApp:** escanea el QR o usa el código por número de teléfono.
   4. **Sincronización:** importa chats, contactos y mensajes.
3. En **Inicio**, pulsa el interruptor circular para activar el agente (pasa de azul a verde).

### Permisos

| Permiso | Para qué se usa |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Conexión con WhatsApp y con el proveedor de IA |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Servicio en primer plano «Agente activo» |
| `POST_NOTIFICATIONS` | Notificación persistente (Android 13+) |
| `RECEIVE_BOOT_COMPLETED` | Volver a arrancar el agente al reiniciar el teléfono |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Evitar que Android corte la conexión |
| `WAKE_LOCK` | Mantener vivo el proceso mientras responde |

## Cómo vincular por QR

1. En **otro** teléfono (el que tiene tu WhatsApp), abre **WhatsApp → Ajustes → Dispositivos vinculados → Vincular un dispositivo**.
2. Escanea el QR que muestra ReplyAI. El QR se renueva solo cada ~20 s, con una cuenta atrás visible.
3. Verás los estados animados: **Esperando QR → Escaneado → Sincronizando → Conectado**.

**¿ReplyAI está instalado en el mismo teléfono que WhatsApp?** Como no puedes escanear tu propia pantalla, pulsa **«Vincular con número de teléfono»**, escribe tu número con el código de país y obtendrás un código de 8 caracteres. En WhatsApp ve a *Dispositivos vinculados → Vincular un dispositivo → Vincular con número de teléfono* e introdúcelo.

La sesión se guarda en el almacenamiento privado de la app (excluido de las copias de seguridad), así que tras reiniciar la app o el teléfono se reconecta sola, con *backoff* exponencial. Si cierras la sesión desde el teléfono, ReplyAI lo detecta y vuelve a mostrar el QR.

> El historial antiguo **no está garantizado**: solo se importa lo que tu teléfono envía en la sincronización inicial.

## Cómo cargar la biblioteca de conocimiento

**Agente → Abrir biblioteca** (o **Inicio → Biblioteca**).

La app trae una base lista para usar:

- **Guías de atención al cliente:** trato respetuoso, método de atención, quejas, cómo tomar una cita y despedidas. La IA las sigue en todas las conversaciones. Puedes editarlas, apagarlas, borrarlas, crear otras o volver a las originales con *Restaurar base*.
- **Datos de mi negocio:** una plantilla apagada hasta que la completes. Las líneas con `[completar]` no se usan.

Además puedes añadir tus propias fuentes:

- **PDF:** se extrae el texto página a página con PdfBox-Android y se muestra el número de páginas. Un PDF escaneado sin texto seleccionable da error.
- **Excel (.xlsx / .xls):** se leen todas las hojas y filas, conservando los encabezados, y se muestra el número de hojas y filas.
- **Texto:** pega horarios, preguntas frecuentes o políticas y pulsa *Guardar*. Se puede editar después.

Cada fuente se procesa en segundo plano con WorkManager y pasa por los estados **Procesando → Indexado**, o **Error** con opción de reintento. Desde el menú ⋯ puedes activar o desactivar, previsualizar, reindexar o eliminar cada fuente.

**Cómo responde el agente:** el contenido se divide en fragmentos de unos 900 caracteres con un solapamiento de 180 y se indexa con **SQLite FTS4**. Antes de cada respuesta, ReplyAI busca los 5 fragmentos más relevantes para el mensaje del cliente, ordenados con el ranking **BM25**, y los añade al prompt. Si no hay información relevante, el agente lo dice y ofrece pasar la consulta a una persona, sin inventar datos.

## Citas y persona responsable

En **Inicio → Citas** eliges los días, el horario, la duración y el **chat responsable**.

- La IA ofrece horas libres, pide confirmación y registra la cita. Si la hora ya está ocupada, no la confirma y propone otras.
- El chat responsable recibe las citas nuevas, las que cancela el cliente y los clientes que piden hablar con una persona, con sus últimos mensajes. La IA nunca responde en ese chat.
- En modo borrador, la cita se registra cuando apruebas el mensaje.

<p align="center"><img src="docs/img/borrador.png" width="190" alt="Borrador que reserva una cita al aprobarlo"></p>

Límites actuales: una sola agenda (una cita a la vez), sin recordatorios automáticos, y al cancelar desde la app no se avisa al cliente.

## Cómo obtener la API key de cada proveedor

Los endpoints ya vienen configurados: solo pegas la key en **Modelos** y pulsas **Verificar**. Los modelos disponibles se detectan solos.

| Proveedor | Dónde obtener la key | Notas |
|---|---|---|
| **Anthropic (Claude)** | https://console.anthropic.com/settings/keys | Modelos detectados vía `/v1/models` |
| **OpenAI (GPT)** | https://platform.openai.com/api-keys | Se filtran solo los modelos de chat |
| **Ollama Cloud** | https://ollama.com/settings/keys | Endpoint compatible con OpenAI `https://ollama.com/v1` |
| **Groq** | https://console.groq.com/keys | Plan gratis con límites por minuto y día; muy rápido (Llama, Qwen, gpt-oss) |
| **Mistral AI** | https://console.mistral.ai/api-keys | Plan gratis «Experiment» con límites de uso |
| **Google Gemini** | https://aistudio.google.com/apikey | Plan gratis para Flash, Flash-Lite y Gemma, con límites; en el plan gratis Google puede usar los datos para mejorar sus modelos |
| **Cerebras** | https://cloud.cerebras.ai/platform | Plan gratis con cuota diaria; muy rápido |
| **LM Studio (local)** | No hace falta key | En LM Studio: *Developer → Start Server* y activa «Serve on Local Network». URL `http://10.0.2.2:1234/v1` desde BlueStacks o el emulador; desde un teléfono, la IP local del PC. Gratis, pero el PC debe estar encendido |
| **OpenRouter** | https://openrouter.ai/settings/keys | Cientos de modelos, incluidos gratuitos (`:free`), con precio y contexto |
| **Personalizado** | — | Cualquier base URL compatible con OpenAI: Ollama local (`http://IP:11434/v1`), LM Studio, Groq, Together… |

En la lista de modelos puedes buscar, filtrar (gratis / de pago / con visión / contexto largo) y refrescar. Toca un modelo para marcarlo como **Principal** o **Respaldo**, o para **Probar modelo**, que muestra la respuesta y la latencia. Si el principal falla tras los reintentos, se usa el de respaldo y, opcionalmente, un mensaje por defecto.

## Funciones del agente

- **Prompt editable** «Cómo debe actuar con los clientes», con las plantillas Servicio al cliente (por defecto), Ventas, Soporte técnico y Ausente/Vacaciones. Incluye los botones *Restablecer* y *Guardar cambios*.
- **Ajustes de respuesta:** creatividad (temperatura), máximo de tokens, longitud de respuesta y memoria por contacto (últimos N mensajes).
- **Modo borrador:** la IA propone la respuesta y tú la apruebas con un toque. El contador de borradores pendientes aparece en Inicio.
- **Reglas:**
  - A quién responde: todos, solo los contactos marcados o todos excepto los marcados.
  - Ignorar grupos y estados.
  - Horario y días activos.
  - Retraso humano configurable de 2 a 15 s, con «escribiendo…».
  - Límite de respuestas por contacto y hora.
  - Palabras o frases completas que pausan el agente o transfieren a una persona, con notificación al dueño.
  - Pausa automática cuando respondes tú a mano.
- **Sin repeticiones:** si la respuesta es casi igual a otra de las últimas 24 horas, la IA la redacta de nuevo; si insiste, no se envía y te avisa.
- **Mensajes seguidos:** se juntan y se contestan una sola vez.
- **Envío seguro:** justo antes de enviar se comprueba que el agente siga activo y que no hayas contestado tú. En modo automático no se responden mensajes con más de 10 minutos de retraso.
- **Multimedia:** las imágenes se envían a la IA si el modelo tiene visión. Las notas de voz, documentos y vídeos reciben una respuesta configurable.
- **Registros:** proveedor, modelo, tokens, latencia y errores de cada petición.

## Seguridad y privacidad

- Las API keys se guardan con **EncryptedSharedPreferences** (AES-256 con Android Keystore).
- La sesión de WhatsApp está en el almacenamiento privado de la app. Las copias de seguridad están desactivadas (`allowBackup=false` y reglas de exclusión).
- No hay servidores intermedios: los mensajes y los fragmentos de la biblioteca solo viajan al proveedor de IA que elijas.
- En **Ajustes** puedes:
  - exportar o importar la configuración (sin keys ni chat responsable);
  - borrar el historial;
  - borrar todos los datos y desvincular la cuenta.

---

## Compilar desde el código

Requisitos: **JDK 17** (el JBR de Android Studio sirve), **Android SDK 34**, y para el motor de WhatsApp también **Go 1.26+** y **Android NDK r26+**.

```bash
git clone --recurse-submodules <URL de este repositorio>

# 1) Motor de WhatsApp: whatsmeow → features/waclient/libs/wabridge.aar
./scripts/build-wabridge.sh          # Windows: powershell -File scripts\build-wabridge.ps1

# 2) APK
./gradlew assembleDebug              # → app/build/outputs/apk/debug/app-debug.apk
```

El repositorio ya incluye un `wabridge.aar` compilado para arm64-v8a, armeabi-v7a y x86_64. Solo hace falta el paso 1 si cambias `waclient-go-wrapper/` o actualizas `wasmeow-src/` (whatsmeow como submódulo de git, referenciada con `replace` en `go.mod`).

### Pruebas

```bash
./gradlew :domain:testDebugUnitTest :features:aiagent:testDebugUnitTest
```

La base de datos usa migraciones de Room: cada cambio de esquema necesita la suya (esquemas en `data/schemas/`).

### Publicar una versión

Con los cambios ya guardados en `main`:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\release.ps1 -Notas "Qué cambió"
```

Sube el número en `version.properties`, pasa las pruebas, compila, guarda el commit y publica el APK en *Releases*. Sin más opciones avanza al número siguiente (`1.0.0-beta.1` → `1.0.0-beta.2`, `1.0.0` → `1.0.1`). Con `-Tipo estable`, `menor` o `mayor` eliges otro salto, y con `-Simular` solo muestra cuál sería.

### Arquitectura (MVVM + Clean Architecture, Hilt)

```
domain/            Modelos y contratos de repositorio (Kotlin puro + serialization)
data/              Room (chats, contactos, mensajes, biblioteca + FTS4, proveedores, logs, borradores, citas),
                   DataStore (ajustes/reglas), SecretStore cifrado, extracción PDF/Excel, Worker de indexación, BM25
features/waclient  WhatsAppRepositoryImpl sobre wabridge.aar: estados, QR (ZXing), reconexión, history sync → Room
features/aiagent   Proveedores (interfaz AiProvider: Anthropic, OpenAI-compatible) con Retrofit,
                   detección de modelos, principal/respaldo, AgentEngine (orquestador) y AppointmentDesk (agenda)
app/               UI Jetpack Compose + Material 3 (Plus Jakarta Sans, paleta de la maqueta),
                   AgentService (foreground), BootReceiver, navegación con barra inferior flotante
waclient-go-wrapper/wabridge   Puente Go ⇄ Kotlin compatible con gomobile (eventos JSON)
```

**Flujo de una respuesta** (`AgentEngine`): mensaje entrante → reglas (ámbito, grupos, horario, pausa, palabras clave, límite por hora) → contexto de Room → guías y fragmentos BM25 de la biblioteca → agenda → modelo principal (reintentos) → respaldo → «escribiendo…» y retraso humano → envío o borrador → registro.

## Licencia

[MIT](LICENSE). El motor de WhatsApp, [whatsmeow](https://github.com/tulir/whatsmeow), se distribuye con su propia licencia, MPL-2.0; el resto de dependencias conserva las suyas.
