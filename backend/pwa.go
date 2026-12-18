package main

import (
	"bytes"
	"mime"
	"net/http"
	"path"
	"strings"
)

// pwaVersion é a única versão da PWA. Ao publicar mudanças no app do motorista,
// incremente este valor: ele atualiza as URLs do shell, o registro do service
// worker e o nome do cache nos dois escopos (/motorista/ e /app/).
const pwaVersion = "20261218-4"

const (
	pwaCachePrefixMotorista = "saintdeni-motorista-v"
	pwaCachePrefixApp       = "saintdeni-motorista-app-v"
)

// Aviso exibido no escopo legado /motorista/ para orientar a troca para /app/.
const pwaLegacyNotice = `<div class="legacy-notice">Este endereço antigo será desativado. <a href="/app/">Abrir o app atualizado</a> e adicione o novo atalho à tela inicial.</div>`

// servePWA entrega os arquivos embutidos do app do motorista. Os mesmos
// arquivos atendem /motorista/ (escopo legado) e /app/ (escopo atual); por isso
// todas as URLs são relativas e os placeholders de versão/cache são
// substituídos aqui, sem reescrever caminhos.
func (s *Server) servePWA(w http.ResponseWriter, r *http.Request, base, cachePrefix string, legacy bool) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		w.Header().Set("Allow", "GET, HEAD")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !strings.HasPrefix(r.URL.Path, base) {
		http.NotFound(w, r)
		return
	}
	rel := strings.TrimPrefix(r.URL.Path, base)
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
		data = bytes.ReplaceAll(data, []byte("__PWA_VERSION__"), []byte(pwaVersion))
		data = bytes.ReplaceAll(data, []byte("__PWA_CACHE_PREFIX__"), []byte(cachePrefix))
		if rel == "index.html" {
			notice := []byte(nil)
			if legacy {
				notice = []byte(pwaLegacyNotice)
			}
			data = bytes.ReplaceAll(data, []byte("<!--PWA_LEGACY_NOTICE-->"), notice)
		}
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
		// A PWA precisa atualizar assim que o backend publicar uma versão nova.
		// Sem isso, proxy/browser podem manter HTML/JS antigos por horas.
		w.Header().Set("Cache-Control", "no-cache, no-store, must-revalidate")
		w.Header().Set("Pragma", "no-cache")
		w.Header().Set("Expires", "0")
	default:
		w.Header().Set("Cache-Control", "public, max-age=86400")
	}
	w.Write(data)
}
