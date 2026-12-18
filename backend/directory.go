package main

import (
	"context"
	"database/sql"
	_ "embed"
	"encoding/json"
	"html/template"
	"math"
	"net/http"
	"strconv"
	"strings"
)

//go:embed web/clientes.html
var directoryHTML string
var directoryTemplate = template.Must(template.New("clientes").Parse(directoryHTML + navigationHTML))

type directoryClient struct {
	ID          string  `json:"id"`
	Name        string  `json:"name"`
	Address     string  `json:"address"`
	Lat         float64 `json:"lat"`
	Lon         float64 `json:"lon"`
	NightPickup bool    `json:"nightPickup"`
	Revision    int64   `json:"revision"`
}

func (s *Store) directory(ctx context.Context) ([]directoryClient, error) {
	rows, err := s.db.QueryContext(ctx, "SELECT id,name,address,lat,lon,revision,night_pickup FROM directory_clients ORDER BY name COLLATE NOCASE,address,id")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []directoryClient{}
	for rows.Next() {
		var c directoryClient
		if err := rows.Scan(&c.ID, &c.Name, &c.Address, &c.Lat, &c.Lon, &c.Revision, &c.NightPickup); err != nil {
			return nil, err
		}
		list = append(list, c)
	}
	return list, rows.Err()
}

func (s *Server) handleDirectoryAPI(w http.ResponseWriter, r *http.Request) {
	if r.Method != "GET" {
		w.Header().Set("Allow", "GET")
		http.Error(w, "Método inválido", 405)
		return
	}
	ip := clientIP(r)
	if !s.authAllowed(ip) {
		http.Error(w, "Aguarde um minuto", 429)
		return
	}
	if _, ok := s.creds.device(r); !ok {
		s.authFailed(ip)
		http.Error(w, "Não autorizado", 401)
		return
	}
	s.authOK(ip)
	list, err := s.store.directory(r.Context())
	if err != nil {
		http.Error(w, "Falha ao consultar clientes", 500)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	json.NewEncoder(w).Encode(list)
}
func (s *Server) handleDirectory(w http.ResponseWriter, r *http.Request) {
	if !s.pageAllowed(w, r) {
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	switch r.Method {
	case "GET":
		list, err := s.store.directory(r.Context())
		if err != nil {
			http.Error(w, "Falha ao consultar clientes", 500)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		directoryTemplate.Execute(w, list)
	case "POST":
		if !sameOrigin(r) {
			http.Error(w, "Origem inválida", 403)
			return
		}
		r.Body = http.MaxBytesReader(w, r.Body, 16384)
		if err := r.ParseForm(); err != nil {
			http.Error(w, "Formulário inválido", 400)
			return
		}
		s.saveDirectoryForm(w, r)
	default:
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "Método inválido", 405)
	}
}
func (s *Server) saveDirectoryForm(w http.ResponseWriter, r *http.Request) {
	form := r.PostForm
	action, id := form.Get("action"), form.Get("id")
	revision, _ := strconv.ParseInt(form.Get("revision"), 10, 64)
	ctx := r.Context()
	var result sql.Result
	var err error
	s.store.writeMu.Lock()
	defer s.store.writeMu.Unlock()
	switch action {
	case "delete":
		result, err = s.store.db.ExecContext(ctx, "DELETE FROM directory_clients WHERE id=? AND revision=?", id, revision)
	case "create", "edit":
		name, address := strings.TrimSpace(form.Get("name")), strings.TrimSpace(form.Get("address"))
		if name == "" || address == "" || len([]rune(name)) > 160 || len([]rune(address)) > 500 {
			http.Error(w, "Confira o nome e o endereço.", 400)
			return
		}
		var lat, lon float64
		if form.Get("lat") != "" || form.Get("lon") != "" {
			var e1, e2 error
			lat, e1 = strconv.ParseFloat(strings.ReplaceAll(form.Get("lat"), ",", "."), 64)
			lon, e2 = strconv.ParseFloat(strings.ReplaceAll(form.Get("lon"), ",", "."), 64)
			if e1 != nil || e2 != nil || math.IsNaN(lat) || math.IsNaN(lon) || math.Abs(lat) > 90 || math.Abs(lon) > 180 || (lat == 0 && lon == 0) {
				http.Error(w, "Confira a latitude e a longitude.", 400)
				return
			}
		}
		night := form.Get("night_pickup") == "1"
		if action == "create" {
			result, err = s.store.db.ExecContext(ctx, "INSERT INTO directory_clients(name,address,lat,lon,night_pickup) VALUES(?,?,?,?,?)", name, address, lat, lon, night)
		} else {
			result, err = s.store.db.ExecContext(ctx, "UPDATE directory_clients SET name=?,address=?,lat=?,lon=?,night_pickup=?,revision=revision+1 WHERE id=? AND revision=?", name, address, lat, lon, night, id, revision)
		}
	default:
		http.Error(w, "Ação inválida", 400)
		return
	}
	if err != nil {
		http.Error(w, "Falha ao salvar o cadastro.", 500)
		return
	}
	if n, _ := result.RowsAffected(); n != 1 {
		http.Error(w, "O cadastro mudou. Volte à lista e atualize a página.", 409)
		return
	}
	http.Redirect(w, r, "/clientes", 303)
}

type nightPickupSet map[[2]string]bool

func (s *Store) nightPickups(ctx context.Context) (nightPickupSet, error) {
	rows, err := s.db.QueryContext(ctx, "SELECT name,address FROM directory_clients WHERE night_pickup=1")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	set := make(nightPickupSet)
	for rows.Next() {
		var name, address string
		if err := rows.Scan(&name, &address); err != nil {
			return nil, err
		}
		set[[2]string{normalizeName(name), normalizeName(address)}] = true
	}
	return set, rows.Err()
}

func (set nightPickupSet) apply(route *Route) {
	for i := range route.Stops {
		st := &route.Stops[i]
		st.NightPickup = set[[2]string{normalizeName(st.Name), normalizeName(st.Address)}]
	}
}
