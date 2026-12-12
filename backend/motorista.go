package main

import (
	"context"
	"database/sql"
	"embed"
	"encoding/json"
	"errors"
	"io/fs"
	"net/http"
	"time"
)

//go:embed web/motorista
var motoristaFiles embed.FS

type motoristaContext struct {
	Device    string            `json:"device"`
	Route     *Route            `json:"route,omitempty"`
	Clients   []directoryClient `json:"clients"`
	Products  []catalogProduct  `json:"products"`
	Templates []routeTemplate   `json:"templates"`
	Now       int64             `json:"now"`
}

func (s *Store) LatestRoute(ctx context.Context, device string) (*Route, int64, error) {
	var (
		updated int64
		payload string
	)
	err := s.db.QueryRowContext(ctx, `SELECT updated, payload FROM routes WHERE device=? ORDER BY updated DESC LIMIT 1`, device).Scan(&updated, &payload)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, 0, nil
	}
	if err != nil {
		return nil, 0, err
	}
	var route Route
	if err := json.Unmarshal([]byte(payload), &route); err != nil {
		return nil, 0, err
	}
	return &route, updated, nil
}

func (s *Server) handleMotoristaContext(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	ip := clientIP(r)
	if !s.authAllowed(ip) {
		w.Header().Set("Retry-After", "60")
		http.Error(w, "muitas tentativas; aguarde um minuto", http.StatusTooManyRequests)
		return
	}
	device, ok := s.creds.device(r)
	if !ok {
		s.authFailed(ip)
		http.Error(w, "não autorizado", http.StatusUnauthorized)
		return
	}
	s.authOK(ip)
	route, _, err := s.store.LatestRoute(r.Context(), device)
	if err != nil {
		http.Error(w, "não foi possível ler a rota", http.StatusInternalServerError)
		return
	}
	clients, err := s.store.directory(r.Context())
	if err != nil {
		http.Error(w, "não foi possível ler os clientes", http.StatusInternalServerError)
		return
	}
	products, err := s.store.listProducts(r.Context())
	if err != nil {
		http.Error(w, "não foi possível ler os produtos", http.StatusInternalServerError)
		return
	}
	templates, err := s.store.Templates(r.Context(), device)
	if err != nil {
		http.Error(w, "não foi possível ler as rotas habituais", http.StatusInternalServerError)
		return
	}
	if templates == nil {
		templates = []routeTemplate{}
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	json.NewEncoder(w).Encode(motoristaContext{
		Device: device, Route: route, Clients: clients, Products: products, Templates: templates, Now: time.Now().Unix(),
	})
}

func (s *Server) handleMotoristaShell(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/motorista" {
		http.Redirect(w, r, "/motorista/", http.StatusMovedPermanently)
		return
	}
	sub, err := fs.Sub(motoristaFiles, "web/motorista")
	if err != nil {
		http.Error(w, "PWA indisponível", http.StatusInternalServerError)
		return
	}
	if r.URL.Path == "/motorista/manifest.webmanifest" {
		w.Header().Set("Content-Type", "application/manifest+json; charset=utf-8")
	}
	// A PWA precisa atualizar assim que o backend publicar uma versão nova.
	// Sem isso, Cloudflare/browser podem manter HTML/JS antigos por horas.
	switch {
	case r.URL.Path == "/motorista/", r.URL.Path == "/motorista/index.html",
		r.URL.Path == "/motorista/app.js", r.URL.Path == "/motorista/app.css",
		r.URL.Path == "/motorista/sw.js", r.URL.Path == "/motorista/manifest.webmanifest":
		w.Header().Set("Cache-Control", "no-cache, no-store, must-revalidate")
		w.Header().Set("Pragma", "no-cache")
		w.Header().Set("Expires", "0")
	default:
		w.Header().Set("Cache-Control", "public, max-age=86400")
	}
	http.StripPrefix("/motorista/", http.FileServer(http.FS(sub))).ServeHTTP(w, r)
}
