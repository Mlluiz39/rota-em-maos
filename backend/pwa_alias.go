package main

import (
	"net/http"
)

// A instalação antiga em /motorista/ pode ficar presa no service worker.
// /app/ serve a mesma PWA em um escopo novo, sem herdar aquele cache.
func (s *Server) handlePWAAlias(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/app" {
		http.Redirect(w, r, "/app/", http.StatusMovedPermanently)
		return
	}
	s.servePWA(w, r, "/app/", pwaCachePrefixApp, false)
}
