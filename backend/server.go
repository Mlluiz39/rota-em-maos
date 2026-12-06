package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"
)

type Server struct {
	store *Store
	creds *credentials
	hub   *hub
}

func NewServer(store *Store, creds *credentials) *Server {
	return &Server{store: store, creds: creds, hub: newHub()}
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
	mux.HandleFunc("/", s.handleRoot)
	mux.HandleFunc("/acompanhar", s.handleAcompanhar)
	mux.HandleFunc("/api/posicao", s.handlePosition)
	mux.HandleFunc("/api/events", s.handleEvents)
	mux.HandleFunc("/api/rota", s.handleRoute)
	mux.HandleFunc("/api/conexao", s.handleConnection)
	return securityHeaders(mux)
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Content-Security-Policy",
			"default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; "+
				"img-src 'self' data: https://*.tile.openstreetmap.org https://www.openstreetmap.org; "+
				"frame-src https://www.openstreetmap.org; connect-src 'self'; base-uri 'none'; form-action 'none'")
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
	if !s.managerAllowed(w, r) {
		return
	}
	data, err := s.buildPanel(r.Context())
	if err != nil {
		http.Error(w, "não foi possível ler as rotas", http.StatusInternalServerError)
		return
	}
	var buf bytes.Buffer
	if err := s.renderPanel(&buf, data); err != nil {
		http.Error(w, "não foi possível montar o painel", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(buf.Bytes())
}

func (s *Server) handleAcompanhar(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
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
	device, ok := s.creds.device(r)
	if !ok {
		http.Error(w, "não autorizado", http.StatusUnauthorized)
		return
	}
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

	// Publica depois de gravar. Um cliente lento não bloqueia a resposta.
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	if s.hub.dashboardCount() > 0 {
		if cards, err := s.renderCards(ctx); err == nil {
			s.hub.publishPanel(cards)
		} else {
			log.Printf("painel: %v", err)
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
	if _, ok := s.creds.device(r); !ok {
		http.Error(w, "não autorizado", http.StatusUnauthorized)
		return
	}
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
	} else if cards, err := s.renderCards(r.Context()); err == nil {
		writeSSE(w, "painel", cards)
	} else {
		writeSSE(w, "erro", []byte("Não foi possível ler as rotas."))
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
