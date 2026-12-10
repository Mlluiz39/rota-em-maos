package main

import (
	"context"
	_ "embed"
	"encoding/json"
	"net/http"
)

//go:embed catalogo.json
var catalogSeed []byte

type catalogProduct struct {
	Code int    `json:"code"`
	Name string `json:"name"`
	Unit string `json:"unit"`
}

func (s *Store) initCatalog() error {
	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err = tx.Exec("CREATE TABLE IF NOT EXISTS catalog_products(code INTEGER PRIMARY KEY,name TEXT NOT NULL,unit TEXT NOT NULL); CREATE TABLE IF NOT EXISTS catalog_versions(version INTEGER PRIMARY KEY)"); err != nil {
		return err
	}
	var exists bool
	if err = tx.QueryRow("SELECT EXISTS(SELECT 1 FROM catalog_versions WHERE version=1)").Scan(&exists); err != nil {
		return err
	}
	if !exists {
		var products []catalogProduct
		if err = json.Unmarshal(catalogSeed, &products); err != nil {
			return err
		}
		for _, p := range products {
			if _, err = tx.Exec("INSERT INTO catalog_products(code,name,unit) VALUES(?,?,?)", p.Code, p.Name, p.Unit); err != nil {
				return err
			}
		}
		if _, err = tx.Exec("INSERT INTO catalog_versions VALUES(1)"); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func (s *Server) handleProducts(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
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
	result, err := s.store.listProducts(r.Context())
	if err != nil {
		http.Error(w, "Falha ao consultar produtos", 500)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	json.NewEncoder(w).Encode(result)
}

func (s *Store) listProducts(ctx context.Context) ([]catalogProduct, error) {
	rows, err := s.db.QueryContext(ctx, "SELECT code,name,unit FROM catalog_products ORDER BY name COLLATE NOCASE,code")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	result := []catalogProduct{}
	for rows.Next() {
		var p catalogProduct
		if err := rows.Scan(&p.Code, &p.Name, &p.Unit); err != nil {
			return nil, err
		}
		result = append(result, p)
	}
	return result, rows.Err()
}
