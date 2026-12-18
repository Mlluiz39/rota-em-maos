package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

type Server struct {
	apkDir   string
	store    *Store
	creds    *credentials
	hub      *hub
	revision atomic.Int64

	authMu    sync.Mutex
	authFails map[string]authAttempt
}

type authAttempt struct {
	count int
	reset time.Time
}

func NewServer(store *Store, creds *credentials) *Server {
	return &Server{store: store, creds: creds, hub: newHub(), authFails: map[string]authAttempt{}}
}

func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err == nil {
		return host
	}
	return r.RemoteAddr
}

func (s *Server) authAllowed(ip string) bool {
	s.authMu.Lock()
	defer s.authMu.Unlock()
	attempt, ok := s.authFails[ip]
	if !ok || time.Now().After(attempt.reset) {
		return true
	}
	return attempt.count < 12
}

func (s *Server) authFailed(ip string) {
	s.authMu.Lock()
	defer s.authMu.Unlock()
	now := time.Now()
	attempt := s.authFails[ip]
	if attempt.reset.IsZero() || now.After(attempt.reset) {
		attempt = authAttempt{reset: now.Add(time.Minute)}
	}
	attempt.count++
	s.authFails[ip] = attempt
}

func (s *Server) authOK(ip string) {
	s.authMu.Lock()
	delete(s.authFails, ip)
	s.authMu.Unlock()
}

type livePayload struct {
	Motorista string    `json:"motorista"`
	Rota      string    `json:"rota"`
	State     string    `json:"state"`
	Location  *Location `json:"location"`
	Received  int64     `json:"received"`
	Now       int64     `json:"now"`
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/login", s.handleLogin)
	mux.HandleFunc("/logout", s.handleLogout)
	mux.HandleFunc("/backup", s.handleBackup)
	mux.HandleFunc("/", s.handleRoot)
	mux.HandleFunc("/acompanhar", s.handleAcompanhar)
	mux.HandleFunc("/relatorios", s.handleReports)
	mux.HandleFunc("/relatorios/editar", s.handleReportEdit)
	mux.HandleFunc("/relatorios/apagar", s.handleReportDelete)
	mux.HandleFunc("/relatorios/limpar", s.handleReportsClear)
	mux.HandleFunc("/relatorios/cliente", s.handleClientReport)
	mux.HandleFunc("/relatorios/cliente.csv", s.handleClientCSV)
	mux.HandleFunc("/parear", s.handlePair)
	mux.HandleFunc("GET /baixar/{kind}", s.handleAPK)
	mux.HandleFunc("/relatorios.csv", s.handleReportCSV)
	mux.HandleFunc("/relatorios/pontos.csv", s.handlePointsCSV)
	mux.HandleFunc("/relatorios/historico.csv", s.handleHistoryCSV)
	mux.HandleFunc("/static/app.css", s.handleCSS)
	mux.HandleFunc("/static/app.js", s.handleJS)
	mux.HandleFunc("/api/posicao", s.handlePosition)
	mux.HandleFunc("/api/painel", s.handlePanel)
	mux.HandleFunc("/api/events", s.handleEvents)
	mux.HandleFunc("/api/rota", s.handleRoute)
	mux.HandleFunc("/api/conexao", s.handleConnection)
	mux.HandleFunc("/produtos", s.handleManageProducts)
	mux.HandleFunc("/clientes", s.handleDirectory)
	mux.HandleFunc("/api/clientes", s.handleDirectoryAPI)
	mux.HandleFunc("/api/produtos", s.handleProducts)
	mux.HandleFunc("/api/motorista/context", s.handleMotoristaContext)
	mux.HandleFunc("/api/motorista/rotas", s.handleMotoristaTemplates)
	mux.HandleFunc("/api/motorista/clientes", s.handleDriverClients)
	mux.HandleFunc("/api/motorista/historico", s.handleMotoristaHistory)
	mux.HandleFunc("/motorista", s.handleMotoristaShell)
	mux.HandleFunc("/app", s.handlePWAAlias)
	mux.HandleFunc("/app/", s.handlePWAAlias)
	mux.HandleFunc("/motorista/", s.handleMotoristaShell)
	mux.HandleFunc("/atualizar-pwa", s.handlePWAUpdate)
	return securityHeaders(mux)
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Content-Security-Policy",
			"default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; "+
				"img-src 'self' data: https://tile.openstreetmap.org https://*.tile.openstreetmap.org https://www.openstreetmap.org; "+
				"frame-src https://www.openstreetmap.org; connect-src 'self'; base-uri 'none'; form-action 'self'")
		next.ServeHTTP(w, r)
	})
}

func (s *Server) managerAllowed(w http.ResponseWriter, r *http.Request) bool {
	if s.creds.manager(r) {
		if s.creds.managerBasic(r) {
			s.creds.setSession(w, r)
		}
		return true
	}
	if r.Method == http.MethodGet {
		w.Header().Set("WWW-Authenticate", `Basic realm="SaintDeni"`)
	}
	http.Error(w, "não autorizado", http.StatusUnauthorized)
	return false
}

func (s *Server) handleRoot(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/" {
		http.NotFound(w, r)
		return
	}
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	device, id := selectionQuery(r)
	data, err := s.buildPanel(r.Context(), device, id)
	if err != nil {
		http.Error(w, "não foi possível ler as rotas", http.StatusInternalServerError)
		return
	}
	page, err := s.renderPage(data)
	if err != nil {
		http.Error(w, "não foi possível montar o painel", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(page)
}

func (s *Server) handlePanel(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	device, id := selectionQuery(r)
	data, err := s.buildPanel(r.Context(), device, id)
	if err != nil {
		http.Error(w, "não foi possível ler as rotas", http.StatusInternalServerError)
		return
	}
	stats, err := s.renderFragment(data, "stats")
	if err != nil {
		http.Error(w, "não foi possível montar o resumo", http.StatusInternalServerError)
		return
	}
	side, err := s.renderFragment(data, "side")
	if err != nil {
		http.Error(w, "não foi possível montar as paradas", http.StatusInternalServerError)
		return
	}
	resp := panelResponse{
		Stats:    stats,
		Side:     side,
		Map:      s.mapPayload(data),
		Online:   data.ActiveDrivers,
		Revision: s.revision.Load(),
	}
	if data.Selected != nil {
		resp.Selected = data.Selected.Device + " · " + data.Selected.Route.Name
	}
	writeJSON(w, resp)
}

func (s *Server) handleReports(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	q := r.URL.Query()
	tab := q.Get("aba")
	filter := q.Get("filtro")
	day := q.Get("dia")
	autoPrint := strings.TrimSpace(q.Get("imprimir")) != ""
	preview := q.Get("visualizar") == "1"
	if preview {
		filter = ""
	}
	if (autoPrint || preview) && normalizeReportDay(day) == "" {
		day = time.Now().Format("2006-01-02")
	}
	device, id := selectionQuery(r)
	data, err := s.buildReport(r.Context(), tab, filter, day, device, id)
	if err != nil {
		http.Error(w, "não foi possível montar os relatórios", http.StatusInternalServerError)
		return
	}
	data.DayPreview = preview
	data.AutoPrint = autoPrint && !preview
	page, err := s.renderReports(data)
	if err != nil {
		http.Error(w, "não foi possível montar os relatórios", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(page)
}

func (s *Server) handleCSS(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "text/css; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache")
	w.Write(appCSS)
}

func (s *Server) handleJS(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "application/javascript; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache")
	w.Write(appJS)
}

func (s *Server) handleAcompanhar(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(acompanharHTML)
}

func (s *Server) handlePosition(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	device, id, err := routeQuery(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	payload, err := s.live(device, id)
	if errors.Is(err, errNotFound) {
		http.Error(w, "rota não encontrada", http.StatusNotFound)
		return
	}
	if err != nil {
		http.Error(w, "não foi possível ler a rota", http.StatusInternalServerError)
		return
	}
	writeJSON(w, payload)
}

func (s *Server) handleRoute(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", "POST")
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
	body := http.MaxBytesReader(w, r.Body, 2<<20)
	route, err := decodeRoute(body)
	if err != nil {
		var tooLarge *http.MaxBytesError
		if errors.As(err, &tooLarge) {
			http.Error(w, "dados grandes demais", http.StatusRequestEntityTooLarge)
			return
		}
		http.Error(w, "dados inválidos: "+err.Error(), http.StatusBadRequest)
		return
	}
	if err := s.store.Save(r.Context(), device, route); err != nil {
		http.Error(w, "não foi possível gravar", http.StatusInternalServerError)
		return
	}

	revision := s.revision.Add(1)
	if s.hub.dashboardCount() > 0 {
		if data, err := json.Marshal(map[string]int64{"revision": revision}); err == nil {
			s.hub.publishPanel(data)
		}
	}
	if s.hub.liveCount(device, route.ID) > 0 {
		if payload, err := s.live(device, route.ID); err == nil {
			if data, err := json.Marshal(payload); err == nil {
				s.hub.publishLive(device, route.ID, data)
			}
		}
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) handleConnection(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", "POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	ip := clientIP(r)
	if !s.authAllowed(ip) {
		w.Header().Set("Retry-After", "60")
		http.Error(w, "muitas tentativas; aguarde um minuto", http.StatusTooManyRequests)
		return
	}
	if _, ok := s.creds.device(r); !ok {
		s.authFailed(ip)
		http.Error(w, "não autorizado", http.StatusUnauthorized)
		return
	}
	s.authOK(ip)
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) handleEvents(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}

	q := r.URL.Query()
	device, idText := q.Get("motorista"), q.Get("rota")
	live := device != "" || idText != ""
	var id int64
	if live {
		if device == "" || idText == "" {
			http.Error(w, "informe motorista e rota", http.StatusBadRequest)
			return
		}
		var err error
		id, err = strconv.ParseInt(idText, 10, 64)
		if err != nil || id < 0 {
			http.Error(w, "rota inválida", http.StatusBadRequest)
			return
		}
	}

	flusher, ok := w.(http.Flusher)
	if !ok {
		http.Error(w, "streaming indisponível", http.StatusInternalServerError)
		return
	}
	sub, unsubscribe := s.hub.subscribe(live, device, id)
	defer unsubscribe()

	w.Header().Set("Content-Type", "text/event-stream; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache, no-store")
	w.Header().Set("Connection", "keep-alive")
	w.Header().Set("X-Accel-Buffering", "no")
	w.WriteHeader(http.StatusOK)
	fmt.Fprint(w, "retry: 3000\n\n")
	flusher.Flush()

	if live {
		if payload, err := s.live(device, id); err == nil {
			if data, err := json.Marshal(payload); err == nil {
				writeSSE(w, "posicao", data)
			}
		} else {
			writeSSE(w, "erro", []byte("Rota não encontrada."))
		}
	} else {
		data, _ := json.Marshal(map[string]int64{"revision": s.revision.Load()})
		writeSSE(w, "painel", data)
	}
	flusher.Flush()

	heartbeat := time.NewTicker(20 * time.Second)
	defer heartbeat.Stop()
	for {
		select {
		case <-r.Context().Done():
			return
		case msg := <-sub.ch:
			writeSSE(w, msg.event, msg.data)
			flusher.Flush()
		case <-heartbeat.C:
			fmt.Fprint(w, ": ping\n\n")
			flusher.Flush()
		}
	}
}

func (s *Server) live(device string, id int64) (livePayload, error) {
	row, err := s.store.Get(context.Background(), device, id)
	if err != nil {
		return livePayload{}, err
	}
	return livePayload{
		Motorista: device,
		Rota:      row.Route.Name,
		State:     row.Route.State,
		Location:  row.Route.Location,
		Received:  row.Updated,
		Now:       time.Now().Unix(),
	}, nil
}

func selectionQuery(r *http.Request) (string, int64) {
	q := r.URL.Query()
	device := q.Get("motorista")
	idText := q.Get("rota")
	if device == "" || idText == "" {
		return "", 0
	}
	id, err := strconv.ParseInt(idText, 10, 64)
	if err != nil || id < 0 {
		return "", 0
	}
	return device, id
}

func routeQuery(r *http.Request) (string, int64, error) {
	q := r.URL.Query()
	device := q.Get("motorista")
	idText := q.Get("rota")
	if device == "" || idText == "" {
		return "", 0, errors.New("informe motorista e rota")
	}
	id, err := strconv.ParseInt(idText, 10, 64)
	if err != nil || id < 0 {
		return "", 0, errors.New("rota inválida")
	}
	return device, id, nil
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	enc := json.NewEncoder(w)
	enc.SetEscapeHTML(true)
	enc.Encode(v)
}

func writeSSE(w http.ResponseWriter, event string, data []byte) {
	fmt.Fprintf(w, "event: %s\n", event)
	for _, line := range strings.Split(string(data), "\n") {
		fmt.Fprintf(w, "data: %s\n", line)
	}
	fmt.Fprint(w, "\n")
}
