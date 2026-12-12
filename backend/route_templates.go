package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"
)

type routeTemplateItem struct {
	DirectoryID string `json:"directoryId,omitempty"`
	Name        string `json:"name"`
	Address     string `json:"address,omitempty"`
	Caixa       int64  `json:"caixa"`
	Tela25      int64  `json:"tela25"`
	Tela30      int64  `json:"tela30"`
}

type routeTemplate struct {
	ID    int64               `json:"id"`
	Name  string              `json:"name"`
	Items []routeTemplateItem `json:"items"`
}

func (s *Store) Templates(ctx context.Context, device string) ([]routeTemplate, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT id,name FROM route_templates WHERE device=? ORDER BY name COLLATE NOCASE,id`, device)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var result []routeTemplate
	for rows.Next() {
		var t routeTemplate
		if err := rows.Scan(&t.ID, &t.Name); err != nil {
			return nil, err
		}
		result = append(result, t)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	for i := range result {
		items, err := s.templateItems(ctx, device, result[i].ID)
		if err != nil {
			return nil, err
		}
		result[i].Items = items
	}
	return result, nil
}

func (s *Store) templateItems(ctx context.Context, device string, id int64) ([]routeTemplateItem, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT directory_id,name,address,caixa,tela25,tela30 FROM route_template_items WHERE device=? AND template=? ORDER BY position`, device, id)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items := []routeTemplateItem{}
	for rows.Next() {
		var item routeTemplateItem
		if err := rows.Scan(&item.DirectoryID, &item.Name, &item.Address, &item.Caixa, &item.Tela25, &item.Tela30); err != nil {
			return nil, err
		}
		items = append(items, item)
	}
	return items, rows.Err()
}

func (s *Store) SaveTemplate(ctx context.Context, device string, name string, items []routeTemplateItem) (routeTemplate, error) {
	name = strings.TrimSpace(name)
	if name == "" || len([]rune(name)) > 80 {
		return routeTemplate{}, errors.New("nome da rota inválido")
	}
	if len(items) > 2000 {
		return routeTemplate{}, errors.New("rotas habituais têm no máximo 2000 clientes")
	}
	for i := range items {
		items[i].Name = strings.TrimSpace(items[i].Name)
		items[i].Address = strings.TrimSpace(items[i].Address)
		items[i].DirectoryID = strings.TrimSpace(items[i].DirectoryID)
		if items[i].Name == "" || items[i].Caixa < 0 || items[i].Tela25 < 0 || items[i].Tela30 < 0 || len([]rune(items[i].Name)) > 160 || len([]rune(items[i].Address)) > 500 {
			return routeTemplate{}, fmt.Errorf("cliente inválido na posição %d", i+1)
		}
	}
	s.writeMu.Lock()
	defer s.writeMu.Unlock()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return routeTemplate{}, err
	}
	defer tx.Rollback()
	now := time.Now().Unix()
	var id int64
	err = tx.QueryRowContext(ctx, `SELECT id FROM route_templates WHERE device=? AND name=?`, device, name).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		res, err := tx.ExecContext(ctx, `INSERT INTO route_templates(device,name,created,updated) VALUES(?,?,?,?)`, device, name, now, now)
		if err != nil {
			return routeTemplate{}, err
		}
		id, err = res.LastInsertId()
		if err != nil {
			return routeTemplate{}, err
		}
	} else if err != nil {
		return routeTemplate{}, err
	} else {
		if _, err := tx.ExecContext(ctx, `UPDATE route_templates SET updated=? WHERE device=? AND id=?`, now, device, id); err != nil {
			return routeTemplate{}, err
		}
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM route_template_items WHERE device=? AND template=?`, device, id); err != nil {
		return routeTemplate{}, err
	}
	for i, item := range items {
		if _, err := tx.ExecContext(ctx, `INSERT INTO route_template_items(device,template,position,directory_id,name,address,caixa,tela25,tela30) VALUES(?,?,?,?,?,?,?,?,?)`,
			device, id, i, item.DirectoryID, item.Name, item.Address, item.Caixa, item.Tela25, item.Tela30); err != nil {
			return routeTemplate{}, err
		}
	}
	if err := tx.Commit(); err != nil {
		return routeTemplate{}, err
	}
	return routeTemplate{ID: id, Name: name, Items: items}, nil
}

func (s *Store) DeleteTemplate(ctx context.Context, device string, id int64) error {
	s.writeMu.Lock()
	defer s.writeMu.Unlock()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `DELETE FROM route_template_items WHERE device=? AND template=?`, device, id); err != nil {
		return err
	}
	res, err := tx.ExecContext(ctx, `DELETE FROM route_templates WHERE device=? AND id=?`, device, id)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return errors.New("rota habitual não encontrada")
	}
	return tx.Commit()
}

type templateRequest struct {
	Name  string              `json:"name"`
	Items []routeTemplateItem `json:"items"`
}

func (s *Server) handleMotoristaTemplates(w http.ResponseWriter, r *http.Request) {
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
	switch r.Method {
	case http.MethodGet:
		templates, err := s.store.Templates(r.Context(), device)
		if err != nil {
			http.Error(w, "não foi possível ler as rotas", http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "no-store")
		json.NewEncoder(w).Encode(templates)
	case http.MethodPost:
		r.Body = http.MaxBytesReader(w, r.Body, 2<<20)
		var request templateRequest
		if err := json.NewDecoder(r.Body).Decode(&request); err != nil {
			http.Error(w, "JSON inválido", http.StatusBadRequest)
			return
		}
		template, err := s.store.SaveTemplate(r.Context(), device, request.Name, request.Items)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(template)
	case http.MethodDelete:
		id, err := strconv.ParseInt(r.URL.Query().Get("id"), 10, 64)
		if err != nil || id <= 0 {
			http.Error(w, "rota inválida", http.StatusBadRequest)
			return
		}
		if err := s.store.DeleteTemplate(r.Context(), device, id); err != nil {
			http.Error(w, err.Error(), http.StatusNotFound)
			return
		}
		w.WriteHeader(http.StatusNoContent)
	default:
		w.Header().Set("Allow", "GET, POST, DELETE")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
	}
}
