package main

import (
	"bytes"
	"mime"
	"net/http"
	"path"
	"strings"
)

// A instalação antiga em /motorista/ pode ficar presa no service worker.
// /app/ serve a mesma PWA em um escopo novo, sem herdar aquele cache.
func (s *Server) handlePWAAlias(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/app" {
		http.Redirect(w, r, "/app/", http.StatusMovedPermanently)
		return
	}
	rel := strings.TrimPrefix(r.URL.Path, "/app/")
	if rel == "" || rel == "." {
		rel = "index.html"
	}
	rel = path.Clean(rel)
	if rel == ".." || strings.HasPrefix(rel, "../") || strings.HasPrefix(rel, "/") {
		http.NotFound(w, r)
		return
	}
	data, err := motoristaFiles.ReadFile("web/motorista/" + rel)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	switch rel {
	case "index.html", "app.js", "sw.js", "manifest.webmanifest":
		// Only static/asset paths start with a quote. Do not touch
		// "/api/motorista/..." endpoints used by login and sync.
		data = bytes.ReplaceAll(data, []byte(`"/motorista/`), []byte(`"/app/`))
		data = bytes.ReplaceAll(data, []byte(`'/motorista/`), []byte(`'/app/`))
	}
	if rel == "sw.js" {
		data = bytes.ReplaceAll(data, []byte(`const CACHE = "saintdeni-motorista-v19"`), []byte(`const CACHE = "saintdeni-motorista-app-v8"`))
	}
	contentType := mime.TypeByExtension(path.Ext(rel))
	if rel == "manifest.webmanifest" {
		contentType = "application/manifest+json; charset=utf-8"
	}
	if contentType == "" {
		contentType = "application/octet-stream"
	}
	w.Header().Set("Content-Type", contentType)
	switch rel {
	case "index.html", "app.js", "app.css", "sw.js", "manifest.webmanifest":
		w.Header().Set("Cache-Control", "no-cache, no-store, must-revalidate")
	default:
		w.Header().Set("Cache-Control", "public, max-age=86400")
	}
	w.Write(data)
}
