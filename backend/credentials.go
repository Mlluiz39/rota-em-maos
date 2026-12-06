package main

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	sessionCookie = "saintdeni_sess"
	sessionTTL    = 12 * time.Hour
)

type accessFile struct {
	Gestor    string            `json:"gestor"`
	Aparelhos map[string]string `json:"aparelhos"`
}

type credentials struct {
	path string

	mu      sync.RWMutex
	info    os.FileInfo
	access  accessFile
	loadErr error
}

func newCredentials(path string) *credentials {
	return &credentials{path: path}
}

func (c *credentials) get() (accessFile, error) {
	info, err := os.Stat(c.path)
	if err != nil {
		return accessFile{}, err
	}
	c.mu.RLock()
	if c.info != nil && c.info.ModTime().Equal(info.ModTime()) && c.info.Size() == info.Size() {
		a, e := c.access, c.loadErr
		c.mu.RUnlock()
		return a, e
	}
	c.mu.RUnlock()

	c.mu.Lock()
	defer c.mu.Unlock()
	// Outra requisição pode ter recarregado enquanto esperávamos.
	if c.info != nil && c.info.ModTime().Equal(info.ModTime()) && c.info.Size() == info.Size() {
		return c.access, c.loadErr
	}
	data, err := os.ReadFile(c.path)
	if err != nil {
		c.info, c.loadErr = info, err
		return accessFile{}, err
	}
	var a accessFile
	if err := json.Unmarshal(data, &a); err != nil {
		c.info, c.loadErr = info, fmt.Errorf("acesso.json inválido: %w", err)
		return accessFile{}, c.loadErr
	}
	c.info, c.access, c.loadErr = info, a, nil
	return a, nil
}

func (c *credentials) managerBasic(r *http.Request) bool {
	a, err := c.get()
	if err != nil {
		return false
	}
	user, pass, ok := r.BasicAuth()
	if !ok || user != "gestor" {
		return false
	}
	return subtle.ConstantTimeCompare([]byte(pass), []byte(a.Gestor)) == 1
}

func (c *credentials) manager(r *http.Request) bool {
	if c.managerBasic(r) {
		return true
	}
	return c.validSession(r, time.Now())
}

func (c *credentials) sessionKey(a accessFile) []byte {
	sum := sha256.Sum256([]byte("saintdeni:" + a.Gestor))
	return sum[:]
}

func (c *credentials) cookieValue(a accessFile, now time.Time) string {
	exp := strconv.FormatInt(now.Add(sessionTTL).Unix(), 10)
	mac := hmac.New(sha256.New, c.sessionKey(a))
	mac.Write([]byte("gestor|" + exp))
	return exp + "." + base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
}

func (c *credentials) validSession(r *http.Request, now time.Time) bool {
	cookie, err := r.Cookie(sessionCookie)
	if err != nil {
		return false
	}
	expText, sigText, ok := strings.Cut(cookie.Value, ".")
	if !ok {
		return false
	}
	exp, err := strconv.ParseInt(expText, 10, 64)
	if err != nil || exp < now.Unix() {
		return false
	}
	a, err := c.get()
	if err != nil {
		return false
	}
	mac := hmac.New(sha256.New, c.sessionKey(a))
	mac.Write([]byte("gestor|" + expText))
	want := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	return subtle.ConstantTimeCompare([]byte(sigText), []byte(want)) == 1
}

func (c *credentials) setSession(w http.ResponseWriter, r *http.Request) {
	a, err := c.get()
	if err != nil {
		return
	}
	http.SetCookie(w, &http.Cookie{
		Name:     sessionCookie,
		Value:    c.cookieValue(a, time.Now()),
		Path:     "/",
		MaxAge:   int(sessionTTL.Seconds()),
		HttpOnly: true,
		Secure:   r.TLS != nil,
		SameSite: http.SameSiteLaxMode,
	})
}

func (c *credentials) device(r *http.Request) (string, bool) {
	a, err := c.get()
	if err != nil {
		return "", false
	}
	auth := r.Header.Get("Authorization")
	if !strings.HasPrefix(auth, "Bearer ") {
		return "", false
	}
	token := strings.TrimPrefix(auth, "Bearer ")
	for name, key := range a.Aparelhos {
		if subtle.ConstantTimeCompare([]byte(token), []byte(key)) == 1 {
			return name, true
		}
	}
	return "", false
}

func newToken() (string, error) {
	b := make([]byte, 24)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(b), nil
}

func initAccess(path, deviceName string) error {
	if deviceName == "" {
		deviceName = "Motorista 1"
	}
	gestor, err := newToken()
	if err != nil {
		return err
	}
	device, err := newToken()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	f, err := os.OpenFile(path, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o600)
	if err != nil {
		return fmt.Errorf("já existe acesso.json ou não foi possível criar: %w", err)
	}
	defer f.Close()
	enc := json.NewEncoder(f)
	enc.SetIndent("", "  ")
	return enc.Encode(accessFile{
		Gestor:    gestor,
		Aparelhos: map[string]string{deviceName: device},
	})
}

func addDevice(path, name string) error {
	if name == "" {
		return errors.New("informe --name")
	}
	data, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	var a accessFile
	if err := json.Unmarshal(data, &a); err != nil {
		return err
	}
	if a.Aparelhos == nil {
		a.Aparelhos = map[string]string{}
	}
	if _, exists := a.Aparelhos[name]; exists {
		return fmt.Errorf("aparelho %q já cadastrado", name)
	}
	token, err := newToken()
	if err != nil {
		return err
	}
	a.Aparelhos[name] = token
	tmp := path + ".tmp"
	out, err := json.MarshalIndent(a, "", "  ")
	if err != nil {
		return err
	}
	if err := os.WriteFile(tmp, append(out, '\n'), 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
