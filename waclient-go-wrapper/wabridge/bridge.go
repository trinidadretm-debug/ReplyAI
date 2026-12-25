// Package wabridge expone whatsmeow (protocolo multi-dispositivo de WhatsApp Web)
// a Android mediante gomobile. Solo usa tipos compatibles con gomobile
// (string, bool, int64, error e interfaces), y todos los eventos se entregan
// como JSON a un EventListener implementado en Kotlin.
//
// Compilar:  gomobile bind -target=android -androidapi 26 -o wabridge.aar ./wabridge
package wabridge

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	_ "github.com/mattn/go-sqlite3"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
)

// EventListener lo implementa Kotlin. eventType identifica el evento y
// payload es un objeto JSON.
type EventListener interface {
	OnEvent(eventType string, payload string)
}

// Client envuelve un whatsmeow.Client con su store SQLite persistente.
type Client struct {
	cli      *whatsmeow.Client
	listener EventListener
	mediaDir string

	mu        sync.Mutex
	qrCancel  context.CancelFunc
	downloads bool
}

// NewClient abre (o crea) la sesión en dataDir/whatsmeow.db. La sesión queda
// guardada en el almacenamiento privado de la app, así que tras reiniciar no
// hace falta volver a escanear el QR.
func NewClient(dataDir string, listener EventListener) (*Client, error) {
	if err := os.MkdirAll(dataDir, 0o700); err != nil {
		return nil, err
	}
	mediaDir := filepath.Join(dataDir, "media")
	_ = os.MkdirAll(mediaDir, 0o700)

	ctx := context.Background()
	dbPath := filepath.Join(dataDir, "whatsmeow.db")
	container, err := sqlstore.New(ctx, "sqlite3", "file:"+dbPath+"?_foreign_keys=on&_busy_timeout=5000", waLog.Noop)
	if err != nil {
		return nil, fmt.Errorf("abrir store: %w", err)
	}
	device, err := container.GetFirstDevice(ctx)
	if err != nil {
		return nil, fmt.Errorf("obtener dispositivo: %w", err)
	}
	store.DeviceProps.Os = proto.String("ReplyAI")

	c := &Client{listener: listener, mediaDir: mediaDir, downloads: true}
	c.cli = whatsmeow.NewClient(device, waLog.Noop)
	c.cli.EnableAutoReconnect = true
	c.cli.AddEventHandler(c.handleEvent)
	return c, nil
}

// IsLoggedIn indica si hay una sesión vinculada guardada.
func (c *Client) IsLoggedIn() bool { return c.cli.Store.ID != nil }

// IsConnected indica si el websocket está activo.
func (c *Client) IsConnected() bool { return c.cli.IsConnected() }

// SetMediaDownloads activa la descarga de imágenes y audio recibidos.
func (c *Client) SetMediaDownloads(enabled bool) {
	c.mu.Lock()
	c.downloads = enabled
	c.mu.Unlock()
}

// Connect conecta. Sin sesión, emite eventos "qr" con el texto de
// emparejamiento (se renueva solo cada ~20 s) hasta que el usuario escanea.
func (c *Client) Connect() error {
	if c.cli.IsConnected() {
		return nil
	}
	if c.cli.Store.ID != nil {
		return c.cli.Connect()
	}

	c.mu.Lock()
	if c.qrCancel != nil {
		c.qrCancel()
	}
	ctx, cancel := context.WithCancel(context.Background())
	c.qrCancel = cancel
	c.mu.Unlock()

	qrChan, err := c.cli.GetQRChannel(ctx)
	if err != nil {
		cancel()
		return err
	}
	if err := c.cli.Connect(); err != nil {
		cancel()
		return err
	}
	go func() {
		for item := range qrChan {
			switch item.Event {
			case "code":
				c.emit("qr", map[string]any{"code": item.Code, "timeoutMs": item.Timeout.Milliseconds()})
			case "success":
				c.emit("pair_success", map[string]any{})
			case "timeout":
				c.emit("qr_timeout", map[string]any{})
			case "error":
				msg := "error de emparejamiento"
				if item.Error != nil {
					msg = item.Error.Error()
				}
				c.emit("pair_error", map[string]any{"error": msg})
			default:
				c.emit("qr_event", map[string]any{"event": item.Event})
			}
		}
	}()
	return nil
}

// PairPhone devuelve el código de 8 caracteres para "Vincular con número de
// teléfono". Hay que llamar antes a Connect(). phone: solo dígitos con prefijo.
func (c *Client) PairPhone(phone string) (string, error) {
	phone = strings.Map(func(r rune) rune {
		if r >= '0' && r <= '9' {
			return r
		}
		return -1
	}, phone)
	if phone == "" {
		return "", errors.New("número vacío")
	}
	if !c.cli.IsConnected() {
		if err := c.Connect(); err != nil {
			return "", err
		}
		time.Sleep(1500 * time.Millisecond)
	}
	return c.cli.PairPhone(context.Background(), phone, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
}

// Disconnect cierra el websocket sin borrar la sesión.
func (c *Client) Disconnect() {
	c.mu.Lock()
	if c.qrCancel != nil {
		c.qrCancel()
		c.qrCancel = nil
	}
	c.mu.Unlock()
	c.cli.Disconnect()
}

// Logout desvincula el dispositivo en WhatsApp y borra la sesión local.
func (c *Client) Logout() error {
	if c.cli.Store.ID == nil {
		return nil
	}
	if !c.cli.IsConnected() {
		_ = c.cli.Connect()
	}
	err := c.cli.Logout(context.Background())
	if err != nil {
		// Si no se pudo avisar al servidor, borramos igualmente la sesión local.
		_ = c.cli.Store.Delete(context.Background())
	}
	c.cli.Disconnect()
	return nil
}

// SendText envía un mensaje de texto y devuelve su ID.
func (c *Client) SendText(chat string, text string) (string, error) {
	jid, err := types.ParseJID(chat)
	if err != nil {
		return "", err
	}
	resp, err := c.cli.SendMessage(context.Background(), jid, &waE2E.Message{Conversation: proto.String(text)})
	if err != nil {
		return "", err
	}
	return resp.ID, nil
}

// SendTyping muestra u oculta "escribiendo…" en el chat.
func (c *Client) SendTyping(chat string, typing bool) error {
	jid, err := types.ParseJID(chat)
	if err != nil {
		return err
	}
	state := types.ChatPresencePaused
	if typing {
		state = types.ChatPresenceComposing
	}
	_ = c.cli.SendPresence(context.Background(), types.PresenceAvailable)
	return c.cli.SendChatPresence(context.Background(), jid, state, types.ChatPresenceMediaText)
}

// MarkRead envía la confirmación de lectura (doble check azul).
func (c *Client) MarkRead(chat string, sender string, messageID string, timestampSec int64) error {
	chatJID, err := types.ParseJID(chat)
	if err != nil {
		return err
	}
	senderJID, _ := types.ParseJID(sender)
	return c.cli.MarkRead(context.Background(), []types.MessageID{messageID}, time.Unix(timestampSec, 0), chatJID, senderJID)
}

// GetSelfJSON devuelve {jid, phone, pushName, status, pictureUrl} de la cuenta vinculada.
func (c *Client) GetSelfJSON() string {
	if c.cli.Store.ID == nil {
		return "{}"
	}
	self := c.cli.Store.ID.ToNonAD()
	out := map[string]any{"jid": self.String(), "phone": self.User, "pushName": c.cli.Store.PushName}
	if c.cli.IsConnected() {
		ctx := context.Background()
		if info, err := c.cli.GetUserInfo(ctx, []types.JID{self}); err == nil {
			out["status"] = info[self].Status
		}
		if pic, err := c.cli.GetProfilePictureInfo(ctx, self, &whatsmeow.GetProfilePictureParams{Preview: true}); err == nil && pic != nil {
			out["pictureUrl"] = pic.URL
		}
	}
	return toJSON(out)
}

// GetProfilePictureURL devuelve la URL de la miniatura de perfil o "".
func (c *Client) GetProfilePictureURL(jid string) string {
	parsed, err := types.ParseJID(jid)
	if err != nil || !c.cli.IsConnected() {
		return ""
	}
	pic, err := c.cli.GetProfilePictureInfo(context.Background(), parsed, &whatsmeow.GetProfilePictureParams{Preview: true})
	if err != nil || pic == nil {
		return ""
	}
	return pic.URL
}

// GetContactsJSON devuelve todos los contactos conocidos del store (agenda
// sincronizada por app state + pushnames), resolviendo LID → número cuando el
// mapeo existe. Si no existe, phone queda vacío: Kotlin lo marca "número oculto".
func (c *Client) GetContactsJSON() (string, error) {
	ctx := context.Background()
	all, err := c.cli.Store.Contacts.GetAllContacts(ctx)
	if err != nil {
		return "[]", err
	}
	list := make([]map[string]any, 0, len(all))
	for jid, info := range all {
		list = append(list, c.contactMap(ctx, jid, info))
	}
	return toJSON(list), nil
}

func (c *Client) contactMap(ctx context.Context, jid types.JID, info types.ContactInfo) map[string]any {
	phone := ""
	isLid := jid.Server == types.HiddenUserServer
	if jid.Server == types.DefaultUserServer {
		phone = jid.User
	} else if isLid {
		if pn, err := c.cli.Store.LIDs.GetPNForLID(ctx, jid); err == nil && !pn.IsEmpty() {
			phone = pn.User
		}
	}
	return map[string]any{
		"jid":          jid.String(),
		"agendaName":   firstNonEmpty(info.FullName, info.FirstName),
		"pushName":     info.PushName,
		"businessName": info.BusinessName,
		"phone":        phone,
		"isLid":        isLid,
		"isGroup":      jid.Server == types.GroupServer,
	}
}

// ─── Eventos ────────────────────────────────────────────────────────────

func (c *Client) handleEvent(raw any) {
	switch e := raw.(type) {
	case *events.Connected:
		c.emit("connected", map[string]any{"jid": c.selfJID(), "pushName": c.cli.Store.PushName})
	case *events.Disconnected:
		c.emit("disconnected", map[string]any{})
	case *events.KeepAliveTimeout:
		c.emit("keepalive_timeout", map[string]any{"errorCount": e.ErrorCount})
	case *events.ConnectFailure:
		c.emit("connect_failure", map[string]any{"reason": fmt.Sprint(e.Reason), "message": e.Message})
	case *events.LoggedOut:
		c.emit("logged_out", map[string]any{"reason": fmt.Sprint(e.Reason), "onConnect": e.OnConnect})
	case *events.StreamReplaced:
		c.emit("stream_replaced", map[string]any{})
	case *events.PairSuccess:
		c.emit("pair_success", map[string]any{"jid": e.ID.String(), "businessName": e.BusinessName, "platform": e.Platform})
	case *events.Message:
		c.emit("message", c.messageMap(e, true))
	case *events.HistorySync:
		c.handleHistory(e)
	case *events.PushName:
		c.emit("contact", map[string]any{"jid": e.JID.ToNonAD().String(), "pushName": e.NewPushName})
	case *events.Contact:
		name := ""
		if e.Action != nil {
			name = firstNonEmpty(e.Action.GetFullName(), e.Action.GetFirstName())
		}
		c.emit("contact", map[string]any{"jid": e.JID.ToNonAD().String(), "agendaName": name})
	case *events.AppStateSyncComplete:
		c.emit("app_state_complete", map[string]any{"name": string(e.Name)})
	case *events.OfflineSyncCompleted:
		c.emit("offline_sync_complete", map[string]any{"count": e.Count})
	}
}

// handleHistory reenvía la sincronización inicial conversación a conversación
// para que Kotlin guarde chats y mensajes en Room sin un JSON gigante.
func (c *Client) handleHistory(e *events.HistorySync) {
	data := e.Data
	if data == nil {
		return
	}
	convs := data.GetConversations()
	for _, conv := range convs {
		chatJID, err := types.ParseJID(conv.GetID())
		if err != nil {
			continue
		}
		msgs := make([]map[string]any, 0, len(conv.GetMessages()))
		for _, hm := range conv.GetMessages() {
			web := hm.GetMessage()
			if web == nil {
				continue
			}
			evt, err := c.cli.ParseWebMessage(chatJID, web)
			if err != nil {
				continue
			}
			msgs = append(msgs, c.messageMap(evt, false))
		}
		c.emit("history_chat", map[string]any{
			"chat":      chatJID.String(),
			"name":      conv.GetName(),
			"unread":    conv.GetUnreadCount(),
			"timestamp": int64(conv.GetConversationTimestamp()),
			"isGroup":   chatJID.Server == types.GroupServer,
			"archived":  conv.GetArchived(),
			"messages":  msgs,
		})
	}
	pushnames := data.GetPushnames()
	if len(pushnames) > 0 {
		list := make([]map[string]any, 0, len(pushnames))
		for _, p := range pushnames {
			list = append(list, map[string]any{"jid": p.GetID(), "pushName": p.GetPushname()})
		}
		c.emit("history_pushnames", map[string]any{"items": list})
	}
	c.emit("history_progress", map[string]any{
		"progress":      data.GetProgress(),
		"syncType":      data.GetSyncType().String(),
		"conversations": len(convs),
	})
}

func (c *Client) messageMap(e *events.Message, live bool) map[string]any {
	m := e.Message
	info := e.Info
	out := map[string]any{
		"id":        info.ID,
		"chat":      info.Chat.ToNonAD().String(),
		"sender":    info.Sender.ToNonAD().String(),
		"senderAlt": info.SenderAlt.ToNonAD().String(),
		"pushName":  info.PushName,
		"fromMe":    info.IsFromMe,
		"isGroup":   info.IsGroup,
		"isStatus":  info.Chat == types.StatusBroadcastJID,
		"broadcast": info.Chat.Server == types.BroadcastServer,
		"timestamp": info.Timestamp.Unix(),
		"type":      "other",
		"text":      "",
	}
	if m == nil {
		return out
	}
	switch {
	case m.GetConversation() != "":
		out["type"], out["text"] = "text", m.GetConversation()
	case m.GetExtendedTextMessage() != nil:
		out["type"], out["text"] = "text", m.GetExtendedTextMessage().GetText()
	case m.GetImageMessage() != nil:
		img := m.GetImageMessage()
		out["type"], out["text"], out["mimetype"] = "image", img.GetCaption(), img.GetMimetype()
		if live {
			out["mediaPath"] = c.download(img, info.ID, ".jpg")
		}
	case m.GetAudioMessage() != nil:
		au := m.GetAudioMessage()
		out["type"], out["mimetype"], out["seconds"] = "audio", au.GetMimetype(), au.GetSeconds()
		if live {
			out["mediaPath"] = c.download(au, info.ID, ".ogg")
		}
	case m.GetVideoMessage() != nil:
		out["type"], out["text"] = "video", m.GetVideoMessage().GetCaption()
	case m.GetDocumentMessage() != nil:
		d := m.GetDocumentMessage()
		out["type"], out["text"], out["fileName"], out["mimetype"] = "document", d.GetCaption(), d.GetFileName(), d.GetMimetype()
	case m.GetStickerMessage() != nil:
		out["type"] = "sticker"
	case m.GetReactionMessage() != nil:
		out["type"], out["text"] = "reaction", m.GetReactionMessage().GetText()
	case m.GetProtocolMessage() != nil:
		out["type"] = "protocol"
	}
	return out
}

func (c *Client) download(msg whatsmeow.DownloadableMessage, id string, ext string) string {
	c.mu.Lock()
	enabled := c.downloads
	c.mu.Unlock()
	if !enabled {
		return ""
	}
	data, err := c.cli.Download(context.Background(), msg)
	if err != nil {
		return ""
	}
	path := filepath.Join(c.mediaDir, sanitize(id)+ext)
	if err := os.WriteFile(path, data, 0o600); err != nil {
		return ""
	}
	return path
}

func (c *Client) selfJID() string {
	if c.cli.Store.ID == nil {
		return ""
	}
	return c.cli.Store.ID.ToNonAD().String()
}

func (c *Client) emit(eventType string, payload any) {
	if c.listener == nil {
		return
	}
	c.listener.OnEvent(eventType, toJSON(payload))
}

func toJSON(v any) string {
	b, err := json.Marshal(v)
	if err != nil {
		return "{}"
	}
	return string(b)
}

func firstNonEmpty(values ...string) string {
	for _, v := range values {
		if v != "" {
			return v
		}
	}
	return ""
}

func sanitize(s string) string {
	return strings.Map(func(r rune) rune {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') {
			return r
		}
		return '_'
	}, s)
}
