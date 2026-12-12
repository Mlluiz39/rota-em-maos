package main

import (
	"context"
	"encoding/json"
	"net/http"
	"strconv"
)

type routeSummary struct {
	ID      int64  `json:"id"`
	Name    string `json:"name"`
	State   string `json:"state"`
	Started int64  `json:"started"`
	Ended   int64  `json:"ended"`
	Updated int64  `json:"updated"`
	Stops   int    `json:"stops"`
	Done    int    `json:"done"`
}

func (s *Store) RouteHistory(ctx context.Context, device string, limit int) ([]routeSummary, error) {
	if limit < 1 || limit > 200 {
		limit = 50
	}
	rows, err := s.db.QueryContext(ctx, `SELECT updated,payload FROM routes WHERE device=? ORDER BY updated DESC LIMIT ?`, device, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	result := []routeSummary{}
	for rows.Next() {
		var updated int64
		var payload string
		if err := rows.Scan(&updated, &payload); err != nil {
			return nil, err
		}
		var route Route
		if err := json.Unmarshal([]byte(payload), &route); err != nil {
			continue
		}
		done := 0
		for _, stop := range route.Stops {
			if stop.Status == "done" || stop.Status == "partial" {
				done++
			}
		}
		result = append(result, routeSummary{
			ID: route.ID, Name: route.Name, State: route.State,
			Started: route.Started, Ended: route.Ended, Updated: updated,
			Stops: len(route.Stops), Done: done,
		})
	}
	return result, rows.Err()
}

func (s *Server) handleMotoristaHistory(w http.ResponseWriter, r *http.Request) {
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
	if raw := r.URL.Query().Get("id"); raw != "" {
		id, err := strconv.ParseInt(raw, 10, 64)
		if err != nil || id <= 0 {
			http.Error(w, "saída inválida", http.StatusBadRequest)
			return
		}
		route, err := s.store.Get(r.Context(), device, id)
		if err != nil {
			http.Error(w, "saída não encontrada", http.StatusNotFound)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "no-store")
		json.NewEncoder(w).Encode(route.Route)
		return
	}
	list, err := s.store.RouteHistory(r.Context(), device, 50)
	if err != nil {
		http.Error(w, "não foi possível ler o histórico", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	json.NewEncoder(w).Encode(list)
}
