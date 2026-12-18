package main

import (
	"database/sql"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"time"
)

// VACUUM INTO cria uma cópia independente, inclusive com as transações
// confirmadas no WAL. O arquivo de credenciais fica fora do banco.
func (s *Server) handleBackup(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "private, no-store")
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", http.MethodPost)
		http.Error(w, "Use o botão Baixar backup no painel.", http.StatusMethodNotAllowed)
		return
	}
	if !sameOrigin(r) {
		http.Error(w, "Origem inválida", http.StatusForbidden)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	fail := func() {
		http.Error(w, "Não foi possível gerar um backup válido. Tente novamente.", http.StatusInternalServerError)
	}
	dir, err := os.MkdirTemp("", "saintdeni-backup-*")
	if err != nil {
		fail()
		return
	}
	defer os.RemoveAll(dir)
	path := filepath.Join(dir, "rotas.db")
	if _, err := s.store.db.ExecContext(r.Context(), "VACUUM INTO ?", path); err != nil {
		fail()
		return
	}
	uri := url.URL{Scheme: "file", Path: path, RawQuery: "mode=ro&immutable=1"}
	db, err := sql.Open("sqlite", uri.String())
	if err != nil {
		fail()
		return
	}
	defer db.Close()
	var result string
	if err := db.QueryRowContext(r.Context(), "PRAGMA quick_check").Scan(&result); err != nil || result != "ok" {
		fail()
		return
	}
	file, err := os.Open(path)
	if err != nil {
		fail()
		return
	}
	defer file.Close()
	name := "saintdeni-" + time.Now().Format("2006-01-02-150405") + ".db"
	w.Header().Set("Content-Type", "application/vnd.sqlite3")
	w.Header().Set("Content-Disposition", `attachment; filename="`+name+`"`)
	http.ServeContent(w, r, name, time.Time{}, file)
}
