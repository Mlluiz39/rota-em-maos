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

var pairTmpl = template.Must(template.New("parear").Parse(pairHTML))

type pairData struct {
	Address string
	Devices []pairDevice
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
	if !s.managerAllowed(w, r) {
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
	data := pairData{Address: requestAddress(r)}
	for _, name := range names {
		data.Devices = append(data.Devices, pairDevice{Name: name, Code: codes[name]})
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
	origin := r.Header.Get("Origin")
	if origin == "" {
		return true
	}
	u, err := url.Parse(origin)
	if err != nil {
		return false
	}
	return strings.EqualFold(u.Host, r.Host)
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
