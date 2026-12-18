package main

import (
	"bytes"
	_ "embed"
	"fmt"
	"html/template"
	"math"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

//go:embed web/relatorio_editar.html
var reportEditHTML string

var reportEditTmpl = template.Must(template.New("editar").Funcs(template.FuncMap{
	"inc":       func(i int) int { return i + 1 },
	"dtInput":   datetimeInput,
	"cashInput": cashInput,
}).Parse(reportEditHTML + navigationHTML))

type reportEditData struct {
	Device string
	Route  Route
	Error  string
}

func datetimeInput(ms int64) string {
	if ms <= 0 {
		return ""
	}
	return time.UnixMilli(ms).Local().Format("2006-01-02T15:04")
}

func cashInput(cents int64) string {
	if cents == 0 {
		return ""
	}
	return fmt.Sprintf("%d,%02d", cents/100, cents%100)
}

func (s *Server) handleReportEdit(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodPost {
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	device, id, err := routeQuery(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	row, err := s.store.Get(r.Context(), device, id)
	if err != nil {
		http.Error(w, "viagem não encontrada", http.StatusNotFound)
		return
	}
	data := reportEditData{Device: device, Route: row.Route}
	if r.Method == http.MethodGet {
		s.renderReportEdit(w, data, http.StatusOK)
		return
	}
	if !sameOrigin(r) {
		http.Error(w, "origem inválida", http.StatusForbidden)
		return
	}
	if err := r.ParseForm(); err != nil {
		data.Error = "Não foi possível ler o formulário."
		s.renderReportEdit(w, data, http.StatusBadRequest)
		return
	}
	route := row.Route
	route.Name = strings.TrimSpace(r.FormValue("name"))
	route.State = r.FormValue("state")
	if route.Started, err = parseDateInput(r.FormValue("started")); err != nil {
		data.Error = "Data de saída inválida."
		s.renderReportEdit(w, data, http.StatusBadRequest)
		return
	}
	if route.Ended, err = parseDateInput(r.FormValue("ended")); err != nil {
		data.Error = "Data de término inválida."
		s.renderReportEdit(w, data, http.StatusBadRequest)
		return
	}
	for i := range route.Stops {
		st := &route.Stops[i]
		p := fmt.Sprintf("stop_%d_", i)
		st.Name = strings.TrimSpace(r.FormValue(p + "name"))
		st.Address = strings.TrimSpace(r.FormValue(p + "address"))
		st.ClientNote = strings.TrimSpace(r.FormValue(p + "client_note"))
		previousPayment := st.Payment
		st.Payment = strings.TrimSpace(r.FormValue(p + "payment"))
		if previousPayment != st.Payment {
			st.PaidInPDF = false
		}
		st.Status = r.FormValue(p + "status")
		st.Missing = strings.TrimSpace(r.FormValue(p + "missing"))
		st.Returned = strings.TrimSpace(r.FormValue(p + "returned"))
		st.Note = strings.TrimSpace(r.FormValue(p + "note"))
		if st.Cash, err = parseMoneyInput(r.FormValue(p + "cash")); err != nil {
			data.Error = "Dinheiro inválido na parada " + strconv.Itoa(i+1) + "."
			s.renderReportEdit(w, data, http.StatusBadRequest)
			return
		}
		for name, dst := range map[string]*int64{
			"boxes_left": &st.BoxesLeft, "boxes_back": &st.BoxesBack,
			"tray25": &st.Tray25, "tray30": &st.Tray30,
		} {
			if *dst, err = parseNonNegative(r.FormValue(p + name)); err != nil {
				data.Error = "Quantidade inválida na parada " + strconv.Itoa(i+1) + "."
				s.renderReportEdit(w, data, http.StatusBadRequest)
				return
			}
		}
		if st.NightPickup {
			if st.Night, err = parseNight(r.FormValue(p + "night")); err != nil {
				data.Error = "Opção de telas à noite inválida."
				s.renderReportEdit(w, data, http.StatusBadRequest)
				return
			}
		}
		if st.Delivered, err = parseDateInput(r.FormValue(p + "delivered")); err != nil {
			data.Error = "Horário de entrega inválido."
			s.renderReportEdit(w, data, http.StatusBadRequest)
			return
		}
		if st.Stopped, err = parseDateInput(r.FormValue(p + "stopped")); err != nil {
			data.Error = "Horário de chegada inválido."
			s.renderReportEdit(w, data, http.StatusBadRequest)
			return
		}
	}
	if err := route.validate(); err != nil {
		data.Error = "Confira os dados: " + err.Error()
		s.renderReportEdit(w, data, http.StatusBadRequest)
		return
	}
	if err := s.store.UpdateRoute(r.Context(), device, route); err != nil {
		data.Error = "Não foi possível salvar: " + err.Error()
		s.renderReportEdit(w, data, http.StatusInternalServerError)
		return
	}
	http.Redirect(w, r, "/relatorios?motorista="+url.QueryEscape(device)+"&rota="+strconv.FormatInt(id, 10), http.StatusSeeOther)
}

func (s *Server) renderReportEdit(w http.ResponseWriter, data reportEditData, status int) {
	var buf bytes.Buffer
	if err := reportEditTmpl.Execute(&buf, data); err != nil {
		http.Error(w, "não foi possível montar a edição", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	w.Write(buf.Bytes())
}

func (s *Server) handleReportDelete(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", "POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	if !sameOrigin(r) {
		http.Error(w, "origem inválida", http.StatusForbidden)
		return
	}
	if err := r.ParseForm(); err != nil {
		http.Error(w, "formulário inválido", http.StatusBadRequest)
		return
	}
	device, id, err := routeQuery(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	if _, err := s.store.DeleteRoute(r.Context(), device, id); err != nil {
		http.Error(w, "não foi possível apagar", http.StatusInternalServerError)
		return
	}
	http.Redirect(w, r, "/relatorios", http.StatusSeeOther)
}

func (s *Server) handleReportsClear(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", "POST")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	if !sameOrigin(r) {
		http.Error(w, "origem inválida", http.StatusForbidden)
		return
	}
	if err := s.store.ClearReports(r.Context()); err != nil {
		http.Error(w, "não foi possível limpar", http.StatusInternalServerError)
		return
	}
	http.Redirect(w, r, "/relatorios", http.StatusSeeOther)
}

func parseDateInput(value string) (int64, error) {
	value = strings.TrimSpace(value)
	if value == "" {
		return 0, nil
	}
	for _, layout := range []string{"2006-01-02T15:04", "2006-01-02T15:04:05"} {
		if t, err := time.ParseInLocation(layout, value, time.Local); err == nil {
			return t.UnixMilli(), nil
		}
	}
	return 0, fmt.Errorf("data inválida")
}

func parseNonNegative(value string) (int64, error) {
	value = strings.TrimSpace(value)
	if value == "" {
		return 0, nil
	}
	n, err := strconv.ParseInt(value, 10, 64)
	if err != nil || n < 0 {
		return 0, fmt.Errorf("quantidade inválida")
	}
	return n, nil
}

func parseNight(value string) (int, error) {
	switch strings.TrimSpace(value) {
	case "-1", "":
		return -1, nil
	case "0":
		return 0, nil
	case "1":
		return 1, nil
	default:
		return -1, fmt.Errorf("opção inválida")
	}
}

func parseMoneyInput(value string) (int64, error) {
	value = strings.TrimSpace(value)
	if value == "" {
		return 0, nil
	}
	value = strings.ReplaceAll(value, "R$", "")
	value = strings.ReplaceAll(value, " ", "")
	if strings.Contains(value, ",") {
		value = strings.ReplaceAll(value, ".", "")
		value = strings.Replace(value, ",", ".", 1)
	}
	f, err := strconv.ParseFloat(value, 64)
	if err != nil || f < 0 {
		return 0, fmt.Errorf("valor inválido")
	}
	return int64(math.Round(f * 100)), nil
}
