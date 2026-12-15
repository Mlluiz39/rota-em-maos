package main

import (
	"database/sql"
	"encoding/json"
	"errors"
	"math"
	"net/http"
	"strings"
)

type driverClientRequest struct {
	Action   string  `json:"action"`
	ID       string  `json:"id"`
	Revision int64   `json:"revision"`
	Name     string  `json:"name"`
	Address  string  `json:"address"`
	Lat      float64 `json:"lat"`
	Lon      float64 `json:"lon"`
}

func validClientFields(name, address string, lat, lon float64) bool {
	return name != "" && address != "" &&
		len([]rune(name)) <= 160 && len([]rune(address)) <= 500 &&
		!math.IsNaN(lat) && !math.IsNaN(lon) &&
		math.Abs(lat) <= 90 && math.Abs(lon) <= 180
}

func (s *Server) handleDriverClients(w http.ResponseWriter, r *http.Request) {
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
	r.Body = http.MaxBytesReader(w, r.Body, 32<<10)
	var request driverClientRequest
	if err := json.NewDecoder(r.Body).Decode(&request); err != nil {
		http.Error(w, "JSON inválido", http.StatusBadRequest)
		return
	}
	request.Name, request.Address = strings.TrimSpace(request.Name), strings.TrimSpace(request.Address)
	if request.Action != "delete" && !validClientFields(request.Name, request.Address, request.Lat, request.Lon) {
		http.Error(w, "Confira o nome, o endereço e as coordenadas.", http.StatusBadRequest)
		return
	}
	s.store.writeMu.Lock()
	defer s.store.writeMu.Unlock()
	switch request.Action {
	case "create":
		var client directoryClient
		err := s.store.db.QueryRowContext(r.Context(), `INSERT INTO directory_clients(name,address,lat,lon) VALUES(?,?,?,?) RETURNING id,name,address,lat,lon,revision,night_pickup`,
			request.Name, request.Address, request.Lat, request.Lon).Scan(&client.ID, &client.Name, &client.Address, &client.Lat, &client.Lon, &client.Revision, &client.NightPickup)
		if err != nil {
			http.Error(w, "Falha ao cadastrar o cliente.", http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusCreated)
		json.NewEncoder(w).Encode(client)
	case "edit":
		if request.ID == "" || request.Revision <= 0 {
			http.Error(w, "Cliente inválido.", http.StatusBadRequest)
			return
		}
		var client directoryClient
		err := s.store.db.QueryRowContext(r.Context(), `UPDATE directory_clients SET name=?,address=?,lat=?,lon=?,revision=revision+1 WHERE id=? AND revision=? RETURNING id,name,address,lat,lon,revision,night_pickup`,
			request.Name, request.Address, request.Lat, request.Lon, request.ID, request.Revision).Scan(&client.ID, &client.Name, &client.Address, &client.Lat, &client.Lon, &client.Revision, &client.NightPickup)
		if errors.Is(err, sql.ErrNoRows) {
			http.Error(w, "O cadastro mudou. Atualize a lista e tente novamente.", http.StatusConflict)
			return
		}
		if err != nil {
			http.Error(w, "Falha ao salvar o cliente.", http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(client)
	case "delete":
		if request.ID == "" || request.Revision <= 0 {
			http.Error(w, "Cliente inválido.", http.StatusBadRequest)
			return
		}
		result, err := s.store.db.ExecContext(r.Context(), `DELETE FROM directory_clients WHERE id=? AND revision=?`, request.ID, request.Revision)
		if err != nil {
			http.Error(w, "Falha ao excluir o cliente.", http.StatusInternalServerError)
			return
		}
		if n, _ := result.RowsAffected(); n != 1 {
			http.Error(w, "O cadastro mudou. Atualize a lista e tente novamente.", http.StatusConflict)
			return
		}
		w.WriteHeader(http.StatusNoContent)
	default:
		http.Error(w, "Ação inválida.", http.StatusBadRequest)
	}
	_ = device
}
