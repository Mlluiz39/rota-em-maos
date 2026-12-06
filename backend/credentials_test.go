package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestInitAndAddDevice(t *testing.T) {
	path := filepath.Join(t.TempDir(), "acesso.json")
	if err := initAccess(path, "Van 1"); err != nil {
		t.Fatal(err)
	}
	info, err := os.Stat(path)
	if err != nil {
		t.Fatal(err)
	}
	if info.Mode().Perm() != 0o600 {
		t.Fatalf("permissão: %v", info.Mode().Perm())
	}
	if err := addDevice(path, "Van 2"); err != nil {
		t.Fatal(err)
	}
	if err := addDevice(path, "Van 2"); err == nil {
		t.Fatal("nome duplicado deveria falhar")
	}
	data, _ := os.ReadFile(path)
	var a accessFile
	if err := json.Unmarshal(data, &a); err != nil {
		t.Fatal(err)
	}
	if len(a.Aparelhos) != 2 || a.Aparelhos["Van 1"] == "" || a.Aparelhos["Van 2"] == "" {
		t.Fatalf("aparelhos: %+v", a.Aparelhos)
	}
	if a.Aparelhos["Van 1"] == a.Aparelhos["Van 2"] {
		t.Fatal("chaves deveriam ser diferentes")
	}
	if len(a.Codigos["Van 1"]) != 6 || a.Codigos["Van 1"] == a.Codigos["Van 2"] {
		t.Fatalf("códigos: %+v", a.Codigos)
	}
	creds := newCredentials(path)
	req := httptest.NewRequest(http.MethodPost, "/api/rota", nil)
	req.Header.Set("Authorization", "Bearer "+a.Codigos["Van 1"])
	if name, ok := creds.device(req); !ok || name != "Van 1" {
		t.Fatalf("código curto deveria autenticar: %q %v", name, ok)
	}
}

func TestSessionCookie(t *testing.T) {
	dir := t.TempDir()
	keys := `{"gestor":"secret","aparelhos":{"Van 1":"key1"}}`
	path := filepath.Join(dir, "acesso.json")
	if err := os.WriteFile(path, []byte(keys), 0o600); err != nil {
		t.Fatal(err)
	}
	creds := newCredentials(path)

	req := httptest.NewRequest(http.MethodGet, "/", nil)
	req.SetBasicAuth("gestor", "secret")
	if !creds.managerBasic(req) {
		t.Fatal("Basic deveria autenticar")
	}
	rec := httptest.NewRecorder()
	creds.setSession(rec, req)
	cookies := rec.Result().Cookies()
	if len(cookies) != 1 || cookies[0].Name != sessionCookie {
		t.Fatalf("cookie: %+v", cookies)
	}

	next := httptest.NewRequest(http.MethodGet, "/api/events", nil)
	next.AddCookie(cookies[0])
	if !creds.manager(next) {
		t.Fatal("cookie deveria autenticar")
	}

	expired := httptest.NewRequest(http.MethodGet, "/api/events", nil)
	expired.AddCookie(&http.Cookie{Name: sessionCookie, Value: "1.assinatura"})
	if creds.manager(expired) {
		t.Fatal("cookie expirado não deveria autenticar")
	}
}

func TestSessionExpires(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "acesso.json")
	if err := os.WriteFile(path, []byte(`{"gestor":"secret","aparelhos":{}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	creds := newCredentials(path)
	a, err := creds.get()
	if err != nil {
		t.Fatal(err)
	}
	old := time.Now().Add(-13 * time.Hour)
	value := creds.cookieValue(a, old)
	req := httptest.NewRequest(http.MethodGet, "/", nil)
	req.AddCookie(&http.Cookie{Name: sessionCookie, Value: value})
	if creds.validSession(req, time.Now()) {
		t.Fatal("sessão expirada deveria falhar")
	}
}

func TestCodesAreCreatedForOldAccessFile(t *testing.T) {
	path := filepath.Join(t.TempDir(), "acesso.json")
	if err := os.WriteFile(path, []byte(`{"gestor":"secret","aparelhos":{"Van 1":"long-token"}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	creds := newCredentials(path)
	codes, err := creds.codes()
	if err != nil {
		t.Fatal(err)
	}
	if len(codes["Van 1"]) != 6 {
		t.Fatalf("código não gerado: %+v", codes)
	}
	req := httptest.NewRequest(http.MethodPost, "/api/rota", nil)
	req.Header.Set("Authorization", "Bearer "+codes["Van 1"])
	if name, ok := creds.device(req); !ok || name != "Van 1" {
		t.Fatalf("código migrado não autenticou: %q %v", name, ok)
	}
}
