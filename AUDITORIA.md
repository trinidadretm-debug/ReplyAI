# Auditoría ReplyAI vs. prompt original

Fecha: 2026-10-28 · Alcance: código fuente en `app/`, `domain/`, `data/`, `features/`, `waclient-go-wrapper/` + maqueta de diseño (canvas «ReplyAI – Maqueta de la app Android").

Leyenda: ✅ cumple · 🟡 parcial / solo UI · ❌ falta o simulado

## Resumen

| Área | Estado | Comentario |
|---|---|---|
| 1. Stack técnico | 🟡 | Kotlin/Compose/Hilt/Room/DataStore OK. Sin WorkManager en uso, sin SSE, sin PdfBox. |
| 2. Conexión WhatsApp | ❌ | **Todo simulado.** No hay .aar de whatsmeow; QR y mensajes son falsos. |
| 3. Agente de IA | ❌ | El agente **nunca se invoca** al llegar un mensaje; ignora el prompt guardado. |
| 4. Biblioteca (RAG) | ❌ | PDF y Excel son placeholders; sin chunks, sin FTS/BM25, no se inyecta en el prompt. |
| 5. Proveedores | 🟡 | Interfaz `AiProvider` + Anthropic/OpenAI. Ollama/OpenRouter solo como config; personalizado no persiste. |
| 6. Pantallas | 🟡 | Casi todas existen, pero muchas con datos hardcodeados y sin barra inferior real. |
| 7. Diseño visual | 🟡 | La maqueta sí cumple la paleta; el código Compose usa otra paleta y fuente genérica. |
| 8. Seguridad | 🟡 | EncryptedSharedPreferences/Keystore OK. Falta aviso de ToS, borrar datos real. |
| 9. Entregables | ❌ | No hay README, ni .aar, ni instrucciones funcionales de gomobile. |

**Veredicto:** la app compila y es una *maqueta navegable*, pero **no cumple la función principal** (vincular WhatsApp real y responder con IA usando la biblioteca).

---

## Bloqueantes críticos

1. **WhatsApp es una simulación** — `features/waclient/.../WaClientImpl.kt`: `connect()` hace `delay(1500)` y pone `Connected`; el "QR" es un código aleatorio `XXXX-XXXX` (no el `ref,pubkey,...` de whatsmeow, así que WhatsApp no lo puede escanear); `startMessageListener()` emite mensajes mock de "Ana Pérez" y "Carlos Martínez"; `sendMessage`/`sendTyping`/`markAsRead` no hacen nada.
2. **El wrapper Go no compila** — `waclient-go-wrapper/cmd/wasmobile/main.go`: `store.NewDevice(nil)` y `device.NewContainer()` no existen en whatsmeow; usa store en memoria (sin persistencia); `fmt.Sprintf("%04d", code)` sobre un `string`; además gomobile no exporta `func(Event)` ni `json.RawMessage`. Debe usar `sqlstore.New(...)`, `GetFirstDevice()`, `GetQRChannel()` y un callback-interface.
3. **Duplicidad**: `WaRepositoryImpl` (data) es *otra* simulación independiente con contactos/chats mock; la UI mezcla ambas.
4. **Agente desconectado** — nadie inyecta `AiAgent` ni consume `messageEvents`. No existe el flujo mensaje entrante → filtros → IA → retraso → "escribiendo…" → enviar.
5. **Prompt del usuario ignorado** — `AiAgentImpl.kt:44` llama `buildPrompt(...)` sin `config`, así que siempre usa `AgentConfig.DEFAULT_PROMPT`.
6. **Biblioteca nunca llega al modelo** — `ContextMemory.setKnowledgeBase()` no se llama en ningún sitio.
7. **Límite por hora inefectivo** — `ResponseFilter.recordResponse()` nunca se llama; además el contador es global por hora, no por contacto.
8. **Foreground Service vacío** — solo muestra notificación; no mantiene conexión ni procesa mensajes; solo se arranca desde `BootReceiver` con `startService` (crash en Android 8+ en segundo plano: debe ser `startForegroundService`).

---

## Detalle por sección

### 1. Stack
| Requisito | Estado | Evidencia |
|---|---|---|
| Kotlin + Compose + Material 3 | ✅ | `app/build.gradle.kts` |
| MVVM + Clean + Hilt | ✅ | módulos domain/data/features, ViewModels `@HiltViewModel` |
| Retrofit + OkHttp + kotlinx.serialization | 🟡 | Proveedores usan OkHttp directo; sin SSE/streaming |
| Room (chats, contactos, mensajes, biblioteca, logs) | ✅ | `AppDatabase.kt` (v3, sin migraciones) |
| DataStore | ✅ | `AppPreferences.kt` |
| Secretos cifrados | ✅ | `KeyStoreHelper.kt`, `SessionStorage.kt` |
| Foreground Service + WorkManager | 🟡/❌ | Servicio vacío; WorkManager declarado pero sin ningún Worker |
| minSdk 26 / targetSdk 34 | ✅ | |

### 2. WhatsApp
| Requisito | Estado |
|---|---|
| whatsmeow vía gomobile (.aar) | ❌ no existe el .aar; wrapper roto |
| QR con ZXing regenerado | 🟡 ZXing OK (`QrCodeRenderer`), pero codifica texto falso; refresco a 20 s pero `expiresAt` dice 60 s |
| API `connect/disconnect/onQrCode/onConnectionState/onMessageReceived/sendMessage/sendTyping/markAsRead` | 🟡 firma existe, implementación vacía |
| Instrucciones + cuenta atrás + marco de color | 🟡 UI presente en `ConnectionScreen.kt` |
| Vincular con número (código de 8 caracteres) | ❌ botón presente, sin `PairPhone` real |
| Estados Esperando QR → Escaneado → Sincronizando → Conectado | 🟡 falta estado `Scanned` en `ConnectionState` |
| Sesión persistente / reconexión automática | ❌ `checkSession()` vacío |
| Backoff exponencial, detección de logout | ❌ |
| Exclusión de optimización de batería en onboarding | ❌ permiso declarado, nunca se solicita |
| Pantalla de cuenta vinculada (nombre, número, foto) | ❌ |
| History sync / app state → Room | ❌ datos mock |
| Prioridad agenda → perfil → número, LID "número oculto" | ✅ lógica en `Contact`/`ContactInfo` (bien hecha) |
| Pantalla "Sincronizando chats…" paso 4 | 🟡 diálogo en Ajustes; no es paso 4 del onboarding; `percent` siempre 0 (`totalChatsEstimated` nunca se fija) |
| Recepción de imágenes/voz/documentos | ❌ modelos `ImageMessage/AudioMessage` sin uso; sin documentos |
| "escribiendo…" + retraso 2–15 s | ❌ `getTypingDelay` ≈ latencia ±1 s, ignora `responseDelayMs` |
| Filtros: todos/específicos/excepto | 🟡 lógica en `ResponseFilter`, no conectada |
| Ignorar grupos y estados/difusiones | 🟡 grupos sí; `@lid` se trata erróneamente como grupo; estados no se filtran |
| Horario y días | 🟡 usa **UTC**, no hora local |
| Palabras clave que pausan | 🟡 lista hardcodeada, no usa la configurada en Reglas, no se llama |
| Pausar si el dueño responde manualmente | ❌ |
| Interruptor maestro | 🟡 UI en Dashboard |

### 3. Agente
| Requisito | Estado |
|---|---|
| Campo "Cómo debe actuar con los clientes" | 🟡 existe en `AgentScreen.kt`, pero el valor no llega al modelo |
| Prompt por defecto exacto | 🟡 texto similar pero distinto ("No inventes precios o horarios", falta "Respuestas cortas, máximo 3 frases"); `AgentConfig.DEFAULT_PROMPT` es otro |
| Restablecer / Guardar | ✅ botones presentes |
| Plantillas (Servicio, Ventas, Soporte, Ausente) | ✅ UI · 🟡 los textos de `SystemPromptTemplates` no coinciden con la UI |
| Memoria de N mensajes configurable | 🟡 fijo a 10, en memoria (se pierde al reiniciar), no usa Room |
| Temperatura / max tokens / longitud | 🟡 slider "Creatividad" en UI; no se pasa a la llamada |
| Modo Borrador + contador | ❌ texto "3 borradores" hardcodeado |
| Interruptor de uso de biblioteca | ❌ |
| Reintentos, fallback, mensaje por defecto | 🟡 `ProviderManager` hace fallback, pero `AiAgentImpl` usa `AiApiService` y **envía el texto de error al cliente** ("❌ Error al conectar…") |

### 4. Biblioteca
| Requisito | Estado |
|---|---|
| Botones PDF / Excel / Texto | 🟡 UI; selector genérico `GetContent` |
| PDF con PdfBox + nº páginas | ❌ placeholder `TODO` |
| Excel con POI, todas las hojas | ❌ trata el binario .xlsx como CSV; POI está en `aiagent` pero el parser está en `data` |
| Texto pegado + "Guardar en la biblioteca" | ✅ |
| WorkManager + estados Procesando/Indexado/Error | ❌ |
| Chunks con solapamiento en Room | ❌ |
| FTS4/FTS5 + BM25 | ❌ |
| Inyectar fragmentos relevantes | ❌ (y la versión actual inyectaría *toda* la biblioteca) |
| Menú ⋯ activar/previsualizar/reindexar/eliminar | 🟡 solo eliminar |

### 5. Proveedores
| Requisito | Estado |
|---|---|
| Anthropic | 🟡 lista de modelos **hardcodeada** (Claude 3.x obsoletos), no consulta `/v1/models` |
| OpenAI | ✅ detecta modelos vía `/models` |
| Ollama Cloud | 🟡 solo `ProviderConfig`; URL `api.ollama.ai` incorrecta (es `https://ollama.com/api`) |
| OpenRouter | 🟡 solo config; sin precio/contexto reales de `/models` |
| Proveedor personalizado | 🟡 diálogo; `ProviderRepository` en memoria (se pierde) |
| Estado Sin configurar/Conectado/Error | 🟡 |
| Mostrar/ocultar key + Verificar | 🟡 |
| Filtros gratis/visión/contexto, búsqueda, refrescar | 🟡 heurísticas por nombre |
| Principal + Respaldo | 🟡 fallback fijo Anthropic↔OpenAI |
| Probar modelo con respuesta y latencia | 🟡 devuelve solo `Boolean` |
| Interfaz `AiProvider` | ✅ |
| Keys por proveedor | ❌ solo una API key global en `AppPreferences` |

### 6. Pantallas
| Pantalla | Estado |
|---|---|
| Onboarding 4 pasos | ❌ 3 páginas informativas; sin permisos, proveedor ni sincronización |
| Dashboard | 🟡 estadísticas y gráfico hardcodeados |
| Conversaciones + filtros + Pausar/Responder yo | 🟡 |
| Agente | 🟡 |
| Biblioteca | 🟡 |
| Proveedores / Modelos | 🟡 |
| Reglas | 🟡 UI completa, guardado parcial |
| Registros | ❌ datos mock en `LogsScreen.kt`; sin proveedor/modelo/tokens |
| Ajustes: tema, idioma, exportar/importar, borrar datos | 🟡 faltan exportar/importar |
| Navegación inferior flotante | ❌ `NavigationBar` estándar con `onClick = {}` (no navega) y solo en algunas pantallas |

### 7. Diseño
| Requisito | Estado |
|---|---|
| Paleta #4FC3F7/#29B6F6, #2ECC71, #FF9800/#FB923C, #F5FAFF, #0B1220 | ❌ en código (`Color.kt` usa #3B82F6, #FF6B35, #25D366, #020617) · ✅ en la maqueta |
| Plus Jakarta Sans / Inter | ❌ `FontFamily.SansSerif` · ✅ en la maqueta |
| Esquinas 20–28 dp, glassmorphism | 🟡 |
| Interruptor circular azul→verde con halo | 🟡 en maqueta; revisar en Dashboard |
| Shimmer, indicador "escribiendo…", transiciones | ❌ |
| Modo oscuro completo | 🟡 `DarkThemeColors` existe, colores no son los pedidos |
| Emojis en plantillas | ⚠️ contradice "iconografía Material Symbols" |

### 8. Seguridad
| Requisito | Estado |
|---|---|
| Keys y sesión cifradas | ✅ (pero `allowBackup="true"`: revisar reglas de backup) |
| Sin servidores intermedios | ✅ |
| Borrar historial/datos, desvincular | 🟡 |
| Aviso de ToS de WhatsApp | ❌ no aparece en ninguna pantalla |

### 9. Entregables
| Requisito | Estado |
|---|---|
| Proyecto compilable | ✅ (APK debug generado) |
| Comentarios en partes críticas | 🟡 |
| Instrucciones gomobile + .aar | ❌ `libs.versions.toml` apunta a repo inexistente (`openwakeword/whatsmeow`), versión `latest`; script no aplicable |
| AndroidManifest | ✅ (falta `startForegroundService` y tipo de servicio correcto para conexión persistente) |
| README | ❌ no existe |
| Mocks para previsualizar | ✅ (en exceso: están en el código de producción) |

---

## Orden de trabajo recomendado

1. **Wrapper Go real** (sqlstore SQLite en `filesDir`, QR channel, `PairPhone`, eventos Message/HistorySync/PushName/Contact/LoggedOut, callback-interface compatible con gomobile) y compilar el `.aar`.
2. **`WaClientImpl` sobre el .aar** + eliminar la simulación en `WaRepositoryImpl`; sincronización real a Room.
3. **Orquestador en el Foreground Service**: `messageEvents` → `ResponseFilter` → `AiAgent` → retraso + `sendTyping` → `sendMessage` → log.
4. **Arreglar el agente**: pasar `AgentConfig` real, temperatura/tokens, no enviar errores al cliente, rate limit por contacto, pausa por respuesta manual.
5. **RAG**: PdfBox-Android, POI, Worker de indexación, tabla FTS4 de chunks, recuperación top-k.
6. **Proveedores**: key por proveedor cifrada, Anthropic `/v1/models`, Ollama/OpenRouter reales, persistir personalizados, principal/respaldo.
7. **UI**: onboarding 4 pasos, barra flotante funcional, paleta y fuente de la maqueta, datos reales en Dashboard/Logs, aviso ToS.
8. **README** e instrucciones de compilación.
