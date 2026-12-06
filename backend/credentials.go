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
	"math/big"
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
	Codigos   map[string]string `json:"codigos,omitempty"`
}

type credentials struct {
	path string

	mu      sync.RWMutex
	writeMu sync.Mutex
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
	user, pass, ok := r.BasicAuth()
	if !ok || user != "gestor" {
		return false
	}
	return c.checkPassword(pass)
}

func (c *credentials) checkPassword(password string) bool {
	a, err := c.get()
	if err != nil {
		return false
	}
	return subtle.ConstantTimeCompare([]byte(password), []byte(a.Gestor)) == 1
}

func (c *credentials) clearSession(w http.ResponseWriter) {
	http.SetCookie(w, &http.Cookie{
		Name:     sessionCookie,
		Value:    "",
		Path:     "/",
		MaxAge:   -1,
		HttpOnly: true,
		SameSite: http.SameSiteLaxMode,
	})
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
	for name, code := range a.Codigos {
		if code != "" && subtle.ConstantTimeCompare([]byte(token), []byte(code)) == 1 {
			return name, true
		}
	}
	return "", false
}

func newCode(used map[string]bool) (string, error) {
	for attempt := 0; attempt < 50; attempt++ {
		n, err := rand.Int(rand.Reader, big.NewInt(900000))
		if err != nil {
			return "", err
		}
		code := fmt.Sprintf("%06d", n.Int64()+100000)
		if !used[code] {
			return code, nil
		}
	}
	return "", errors.New("não foi possível gerar um código único")
}

func (c *credentials) saveAccess(a accessFile) error {
	out, err := json.MarshalIndent(a, "", "  ")
	if err != nil {
		return err
	}
	tmp := c.path + ".tmp"
	if err := os.WriteFile(tmp, append(out, '\n'), 0o600); err != nil {
		return err
	}
	if err := os.Rename(tmp, c.path); err != nil {
		return err
	}
	c.mu.Lock()
	c.info = nil
	c.access = a
	c.loadErr = nil
	c.mu.Unlock()
	return nil
}

// ensureCodes cria códigos curtos para aparelhos antigos que só tinham token longo.
func (c *credentials) ensureCodes() error {
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	a, err := c.get()
	if err != nil {
		return err
	}
	used := map[string]bool{}
	for _, code := range a.Codigos {
		if code != "" {
			used[code] = true
		}
	}
	if a.Codigos == nil {
		a.Codigos = map[string]string{}
	}
	changed := false
	for name := range a.Aparelhos {
		if a.Codigos[name] != "" {
			continue
		}
		code, err := newCode(used)
		if err != nil {
			return err
		}
		a.Codigos[name] = code
		used[code] = true
		changed = true
	}
	if changed {
		return c.saveAccess(a)
	}
	return nil
}

func (c *credentials) codes() (map[string]string, error) {
	if err := c.ensureCodes(); err != nil {
		return nil, err
	}
	a, err := c.get()
	if err != nil {
		return nil, err
	}
	out := map[string]string{}
	for name, code := range a.Codigos {
		out[name] = code
	}
	return out, nil
}

func (c *credentials) rotateCode(name string) (string, error) {
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	a, err := c.get()
	if err != nil {
		return "", err
	}
	if _, ok := a.Aparelhos[name]; !ok {
		return "", fmt.Errorf("aparelho %q não encontrado", name)
	}
	used := map[string]bool{}
	for _, code := range a.Codigos {
		if code != "" {
			used[code] = true
		}
	}
	code, err := newCode(used)
	if err != nil {
		return "", err
	}
	if a.Codigos == nil {
		a.Codigos = map[string]string{}
	}
	a.Codigos[name] = code
	if err := c.saveAccess(a); err != nil {
		return "", err
	}
	return code, nil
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
	code, err := newCode(map[string]bool{})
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
		Codigos:   map[string]string{deviceName: code},
	})
}

func (c *credentials) addDevice(name string) error {
	name = strings.TrimSpace(name)
	if name == "" {
		return errors.New("informe o nome do motorista")
	}
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	a, err := c.get()
	if err != nil {
		return err
	}
	if a.Aparelhos == nil {
		a.Aparelhos = map[string]string{}
	}
	if _, exists := a.Aparelhos[name]; exists {
		return fmt.Errorf("motorista %q já cadastrado", name)
	}
	token, err := newToken()
	if err != nil {
		return err
	}
	used := map[string]bool{}
	for _, code := range a.Codigos {
		if code != "" {
			used[code] = true
		}
	}
	code, err := newCode(used)
	if err != nil {
		return err
	}
	a.Aparelhos[name] = token
	if a.Codigos == nil {
		a.Codigos = map[string]string{}
	}
	a.Codigos[name] = code
	return c.saveAccess(a)
}

func (c *credentials) removeDevice(name string) error {
	name = strings.TrimSpace(name)
	if name == "" {
		return errors.New("informe o nome do motorista")
	}
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	a, err := c.get()
	if err != nil {
		return err
	}
	if _, exists := a.Aparelhos[name]; !exists {
		return fmt.Errorf("motorista %q não encontrado", name)
	}
	delete(a.Aparelhos, name)
	delete(a.Codigos, name)
	return c.saveAccess(a)
}

func addDevice(path, name string) error {
	return newCredentials(path).addDevice(name)
}

func removeDevice(path, name string) error {
	return newCredentials(path).removeDevice(name)
}
