package main

import (
	"bytes"
	_ "embed"
	"html/template"
	"net/http"
	"net/url"
	"strings"
	"time"
)

//go:embed web/login.html
var loginHTML string

var loginTmpl = template.Must(template.New("login").Parse(loginHTML))

type loginData struct {
	Next  string
	Error string
}

// pageAllowed mantém a compatibilidade com Basic, mas nunca devolve 401 no navegador:
// sem sessão (ou com credencial antiga), manda para /login.
func (s *Server) pageAllowed(w http.ResponseWriter, r *http.Request) bool {
	if s.creds.validSession(r, time.Now()) {
		return true
	}
	if s.creds.managerBasic(r) {
		s.creds.setSession(w, r)
		return true
	}
	next := r.URL.RequestURI()
	http.Redirect(w, r, "/login?next="+url.QueryEscape(next), http.StatusSeeOther)
	return false
}

func (s *Server) handleLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodPost {
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if r.Method == http.MethodGet && s.creds.validSession(r, time.Now()) {
		http.Redirect(w, r, "/", http.StatusSeeOther)
		return
	}
	data := loginData{Next: safeNext(r.URL.Query().Get("next"))}
	if r.Method == http.MethodGet {
		s.renderLogin(w, data, http.StatusOK)
		return
	}
	if !sameOrigin(r) {
		http.Error(w, "origem inválida", http.StatusForbidden)
		return
	}
	if err := r.ParseForm(); err != nil {
		data.Error = "Não foi possível ler o formulário."
		s.renderLogin(w, data, http.StatusBadRequest)
		return
	}
	data.Next = safeNext(r.FormValue("next"))
	ip := clientIP(r)
	if !s.authAllowed(ip) {
		w.Header().Set("Retry-After", "60")
		http.Error(w, "muitas tentativas; aguarde um minuto", http.StatusTooManyRequests)
		return
	}
	if !s.creds.checkPassword(r.FormValue("senha")) {
		s.authFailed(ip)
		data.Error = "Senha incorreta. Tente novamente."
		s.renderLogin(w, data, http.StatusUnauthorized)
		return
	}
	s.authOK(ip)
	s.creds.setSession(w, r)
	if data.Next == "" {
		data.Next = "/"
	}
	http.Redirect(w, r, data.Next, http.StatusSeeOther)
}

func (s *Server) handleLogout(w http.ResponseWriter, r *http.Request) {
	s.creds.clearSession(w)
	http.Redirect(w, r, "/login", http.StatusSeeOther)
}

func (s *Server) renderLogin(w http.ResponseWriter, data loginData, status int) {
	var buf bytes.Buffer
	if err := loginTmpl.Execute(&buf, data); err != nil {
		http.Error(w, "não foi possível montar o login", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	w.Write(buf.Bytes())
}

func safeNext(next string) string {
	next = strings.TrimSpace(next)
	if !strings.HasPrefix(next, "/") || strings.HasPrefix(next, "//") || strings.HasPrefix(next, "/login") {
		return "/"
	}
	return next
}
