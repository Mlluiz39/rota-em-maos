package main

import (
	"database/sql"
	_ "embed"
	"html/template"
	"net/http"
	"strconv"
	"strings"
	"unicode"
)

//go:embed web/produtos.html
var productsHTML string
var productsTemplate = template.Must(template.New("produtos").Parse(productsHTML + navigationHTML))

func (s *Server) handleManageProducts(w http.ResponseWriter, r *http.Request) {
	if !s.pageAllowed(w, r) {
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	switch r.Method {
	case http.MethodGet:
		products, err := s.store.listProducts(r.Context())
		if err != nil {
			http.Error(w, "Falha ao consultar produtos.", 500)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		productsTemplate.Execute(w, products)
	case http.MethodPost:
		if !sameOrigin(r) {
			http.Error(w, "Origem inválida.", 403)
			return
		}
		r.Body = http.MaxBytesReader(w, r.Body, 16384)
		if err := r.ParseForm(); err != nil {
			http.Error(w, "Formulário inválido.", 400)
			return
		}
		s.saveProductForm(w, r)
	default:
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "Método inválido.", 405)
	}
}

func (s *Server) saveProductForm(w http.ResponseWriter, r *http.Request) {
	form := r.PostForm
	code, err := strconv.ParseInt(form.Get("code"), 10, 32)
	if err != nil || code < 1 {
		http.Error(w, "Informe um código inteiro positivo.", 400)
		return
	}

	action := form.Get("action")
	name, unit := strings.TrimSpace(form.Get("name")), strings.TrimSpace(form.Get("unit"))
	if action == "edit" || action == "create" {
		if name == "" || unit == "" || len([]rune(name)) > 160 || len([]rune(unit)) > 24 || strings.IndexFunc(name+unit, unicode.IsControl) >= 0 {
			http.Error(w, "Confira o nome e a unidade do produto.", 400)
			return
		}
	}

	ctx := r.Context()
	var result sql.Result
	s.store.writeMu.Lock()
	defer s.store.writeMu.Unlock()
	switch action {
	case "create":
		result, err = s.store.db.ExecContext(ctx, "INSERT INTO catalog_products(code,name,unit) VALUES(?,?,?) ON CONFLICT(code) DO NOTHING", code, name, unit)
	case "edit":
		result, err = s.store.db.ExecContext(ctx, "UPDATE catalog_products SET name=?,unit=? WHERE code=? AND name=? AND unit=?", name, unit, code, form.Get("old_name"), form.Get("old_unit"))
	case "delete":
		result, err = s.store.db.ExecContext(ctx, "DELETE FROM catalog_products WHERE code=? AND name=? AND unit=?", code, form.Get("old_name"), form.Get("old_unit"))
	default:
		http.Error(w, "Ação inválida.", 400)
		return
	}
	if err != nil {
		http.Error(w, "Falha ao salvar o produto.", 500)
		return
	}
	if n, _ := result.RowsAffected(); n != 1 {
		if action == "create" {
			http.Error(w, "Já existe um produto com este código.", 409)
		} else {
			http.Error(w, "O produto mudou. Atualize a lista e tente novamente.", 409)
		}
		return
	}
	http.Redirect(w, r, "/produtos", http.StatusSeeOther)
}
