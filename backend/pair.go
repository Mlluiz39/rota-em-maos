package main

import (
	"bytes"
	_ "embed"
	"fmt"
	"html/template"
	"net"
	"net/http"
	"net/url"
	"sort"
	"strings"
)

//go:embed web/parear.html
var pairHTML string

var pairTmpl = template.Must(template.New("parear").Parse(pairHTML + navigationHTML))

type pairData struct {
	APKs         map[string]apkFile
	PWAVersion   string
	Address      string
	MotoristaURL string
	Devices      []pairDevice
	Orphans      []string
}

type pairDevice struct {
	Name string
	Code string
}

func (s *Server) handlePair(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodPost {
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	if r.Method == http.MethodPost {
		if !sameOrigin(r) {
			http.Error(w, "origem inválida", http.StatusForbidden)
			return
		}
		if err := r.ParseForm(); err != nil {
			http.Error(w, "formulário inválido", http.StatusBadRequest)
			return
		}
		action := strings.TrimSpace(r.FormValue("acao"))
		name := strings.TrimSpace(r.FormValue("nome"))
		var err error
		switch action {
		case "add":
			err = s.creds.addDevice(name)
		case "remove":
			err = s.creds.removeDevice(name)
		case "rotate":
			if name == "" {
				err = fmt.Errorf("informe o aparelho")
			} else {
				_, err = s.creds.rotateCode(name)
			}
		case "purge":
			if name == "" {
				err = fmt.Errorf("informe o aparelho")
				break
			}
			var codes map[string]string
			codes, err = s.creds.codes()
			if err != nil {
				break
			}
			if _, stillHasAccess := codes[name]; stillHasAccess {
				err = fmt.Errorf("remova o acesso antes de apagar o histórico")
				break
			}
			_, err = s.store.DeleteDeviceData(r.Context(), name)
		default:
			http.Error(w, "ação inválida", http.StatusBadRequest)
			return
		}
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		http.Redirect(w, r, "/parear?ok="+action, http.StatusSeeOther)
		return
	}

	codes, err := s.creds.codes()
	if err != nil {
		http.Error(w, "não foi possível ler os códigos", http.StatusInternalServerError)
		return
	}
	names := make([]string, 0, len(codes))
	for name := range codes {
		names = append(names, name)
	}
	sort.Strings(names)
	data := pairData{APKs: s.localAPKs(), PWAVersion: pwaVersion, Address: requestAddress(r), MotoristaURL: requestAddress(r) + "/app/"}
	for _, name := range names {
		data.Devices = append(data.Devices, pairDevice{Name: name, Code: codes[name]})
	}
	if devices, err := s.store.DevicesWithData(r.Context()); err == nil {
		for _, name := range devices {
			if _, hasAccess := codes[name]; !hasAccess {
				data.Orphans = append(data.Orphans, name)
			}
		}
	}
	var buf bytes.Buffer
	if err := pairTmpl.Execute(&buf, data); err != nil {
		http.Error(w, "não foi possível montar a página", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(buf.Bytes())
}

func sameOrigin(r *http.Request) bool {
	// Navegadores modernos dizem explicitamente se o POST é do mesmo site.
	// Isso também cobre proxy reverso, onde Origin e Host podem diferir.
	switch strings.ToLower(r.Header.Get("Sec-Fetch-Site")) {
	case "same-origin", "none":
		return true
	case "cross-site", "same-site":
		return false
	}

	origin := r.Header.Get("Origin")
	if origin == "" {
		return true
	}
	u, err := url.Parse(origin)
	if err != nil || u.Host == "" {
		return false
	}
	allowed := []string{r.Host}
	for _, h := range strings.Split(r.Header.Get("X-Forwarded-Host"), ",") {
		if h = strings.TrimSpace(h); h != "" {
			allowed = append(allowed, h)
		}
	}
	for _, host := range allowed {
		if sameHost(u.Host, host) {
			return true
		}
	}
	return false
}

func sameHost(a, b string) bool {
	a = strings.TrimSuffix(strings.ToLower(a), ".")
	b = strings.TrimSuffix(strings.ToLower(b), ".")
	if a == b {
		return true
	}
	// Se um lado não tem porta, compara só o hostname.
	ah, ap := splitHostPort(a)
	bh, bp := splitHostPort(b)
	return ah != "" && ah == bh && (ap == "" || bp == "" || ap == bp)
}

func splitHostPort(host string) (string, string) {
	host = strings.TrimSpace(host)
	if strings.HasPrefix(host, "[") {
		if i := strings.LastIndex(host, "]"); i > 0 {
			name := host[1:i]
			port := strings.TrimPrefix(host[i+1:], ":")
			return name, port
		}
	}
	if i := strings.LastIndex(host, ":"); i > 0 && strings.Count(host, ":") == 1 {
		return host[:i], host[i+1:]
	}
	return host, ""
}

func requestAddress(r *http.Request) string {
	scheme := "http"
	if r.TLS != nil || strings.EqualFold(r.Header.Get("X-Forwarded-Proto"), "https") {
		scheme = "https"
	}
	host := r.Host
	hostname, port, err := net.SplitHostPort(host)
	if err == nil && (hostname == "127.0.0.1" || hostname == "::1") {
		host = "localhost:" + port
	}
	return scheme + "://" + host
}
