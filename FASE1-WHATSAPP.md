# Fase 1: Integración WhatsApp Client

## 1.1 Compilar whatsmeow con gomobile

Primero, necesitamos compilar whatsmeow para Android:

```bash
# Instalar gomobile si no está instalado
go install golang.org/x/mobile/cmd/gomobile@latest
gomobile init

# Compilar para Android
cd wasmeow-src
gomobile bind -target=android -o waclient.aar github.com/tulir/whatsmeow
```

## 1.2 Integrar WaClient existente con whatsmeow

El WaClient actual necesita ser modificado para usar whatsmeow:

```kotlin
interface WaClient {
    suspend fun connect()
    suspend fun disconnect()
    fun onQrCodeGenerated(callback: (String) -> Unit)
    fun onConnectionStateChange(callback: (ConnectionState) -> Unit)
    fun onMessageReceived(callback: (Message) -> Unit)
    suspend fun sendMessage(chatId: String, text: String): Boolean
    suspend fun sendTyping(chatId: String)
    suspend fun markAsRead(chatId: String)
    fun getConnectionState(): ConnectionState
    fun getQrCode(): String?
    fun isConnected(): Boolean
}
```

## 1.3 Implementación de QR Code con ZXing

Ya tenemos ZXing en las dependencias. Implementaremos:

```kotlin
class QrCodeRenderer {
    fun generateQRCode(text: String): ImageBitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 256, 256)
        return matrix.toImageBitmap()
    }
    
    fun regenerateWithTimer(text: String, timeoutMs: Long): Flow<ImageBitmap> {
        // Timer logic with regeneration
    }
}
```

## 1.4 Session Persistence

```kotlin
class SessionStorage {
    suspend fun saveSession(session: ByteArray)
    suspend fun loadSession(): ByteArray?
    suspend fun deleteSession()
}
```

## 1.5 Foreground Service para mantener conexión

```kotlin
class AgentForegroundService : Service() {
    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, createNotification())
        startWhatsAppConnection()
    }
    
    private fun startWhatsAppConnection() {
        // Mantener whatsmeow corriendo en segundo plano
    }
}
```

## 1.6 Estados de Conexión

```kotlin
sealed class ConnectionState {
    object Disconnected : ConnectionState()
    object WaitingQR : ConnectionState()
    object Scanning : ConnectionState()
    object Connecting : ConnectionState()
    object Syncing : ConnectionState()
    object Connected : ConnectionState()
    object Error : ConnectionState()
    
    data class Error(val message: String) : ConnectionState()
}
```

## Próximos pasos:
1. Compilar whatsmeow .aar
2. Integrar en WaClientImpl
3. Actualizar ConnectionScreen con estados completos
4. Implementar session persistence
5. Agregar Foreground Service