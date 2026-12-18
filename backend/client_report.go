package main

import (
	"bytes"
	"context"
	_ "embed"
	"encoding/csv"
	"fmt"
	"html/template"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"time"
)

//go:embed web/cliente.html
var clientHTML string

var clientTmpl = template.Must(template.New("cliente").Funcs(template.FuncMap{
	"money":         money,
	"msDate":        reportDate,
	"msClock":       reportClock,
	"status":        statusLabel,
	"statusClass":   statusClass,
	"paymentStatus": paymentState,
	"paymentClass":  paymentStateClass,
	"paymentMethod": paymentMethodLabel,
	"clientObs":     clientObservation,
	"deliveryLine":  deliveryLine,
	"deliveryLines": deliveryLines,
	"arrivalClock":  arrivalClock,
	"night":         nightLabel,
	"inc":           func(i int) int { return i + 1 },
	"clientURL":     clientURL,
	"today":         todayLabel,
}).Parse(clientHTML))

type clientVisit struct {
	Device    string
	RouteID   int64
	RouteName string
	Started   int64
	Updated   int64
	Stop      Stop
}

type clientReport struct {
	ID           int64
	Name         string
	Address      string
	Visits       []clientVisit
	Cash         int64
	BoxesLeft    int64
	BoxesBack    int64
	Tray25       int64
	Tray30       int64
	First        int64
	Last         int64
	QueryCliente string
	QueryNome    string
}

func clientURL(s Stop) string {
	q := url.Values{}
	if s.Client > 0 {
		q.Set("cliente", strconv.FormatInt(s.Client, 10))
	}
	if strings.TrimSpace(s.Name) != "" {
		q.Set("nome", strings.TrimSpace(s.Name))
	}
	return "/relatorios/cliente?" + q.Encode()
}

func (s *Server) buildClientReport(ctx context.Context, id int64, name string) (clientReport, error) {
	rows, err := s.store.List(ctx)
	if err != nil {
		return clientReport{}, err
	}
	name = strings.TrimSpace(name)
	normalized := strings.ToLower(name)
	data := clientReport{ID: id, Name: name, QueryCliente: strconv.FormatInt(id, 10), QueryNome: name}
	if id <= 0 {
		data.QueryCliente = ""
	}
	for _, row := range rows {
		for _, stop := range row.Route.Stops {
			match := false
			switch {
			case id > 0 && stop.Client > 0:
				match = stop.Client == id
			case id > 0 && stop.Client == 0:
				match = normalized != "" && strings.ToLower(strings.TrimSpace(stop.Name)) == normalized
			case normalized != "":
				match = strings.ToLower(strings.TrimSpace(stop.Name)) == normalized
			}
			if !match {
				continue
			}
			started := routeStarted(row.Route, row.Updated)
			data.Visits = append(data.Visits, clientVisit{
				Device: row.Device, RouteID: row.Route.ID, RouteName: row.Route.Name,
				Started: started, Updated: row.Updated, Stop: stop,
			})
			data.Cash += stop.Cash
			data.BoxesLeft += stop.BoxesLeft
			data.BoxesBack += stop.BoxesBack
			data.Tray25 += stop.Tray25
			data.Tray30 += stop.Tray30
			if data.First == 0 || started < data.First {
				data.First = started
			}
			if started > data.Last {
				data.Last = started
			}
			if data.Name == "" {
				data.Name = stop.Name
			}
			if data.Address == "" && strings.TrimSpace(stop.Address) != "" {
				data.Address = stop.Address
			}
		}
	}
	sort.SliceStable(data.Visits, func(i, j int) bool { return data.Visits[i].Started > data.Visits[j].Started })
	return data, nil
}

func (s *Server) handleClientReport(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.pageAllowed(w, r) {
		return
	}
	id, _ := strconv.ParseInt(strings.TrimSpace(r.URL.Query().Get("cliente")), 10, 64)
	name := strings.TrimSpace(r.URL.Query().Get("nome"))
	if id <= 0 && name == "" {
		http.Error(w, "informe o cliente", http.StatusBadRequest)
		return
	}
	data, err := s.buildClientReport(r.Context(), id, name)
	if err != nil {
		http.Error(w, "não foi possível montar o cliente", http.StatusInternalServerError)
		return
	}
	var buf bytes.Buffer
	if err := clientTmpl.Execute(&buf, data); err != nil {
		http.Error(w, "não foi possível montar o cliente", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Write(buf.Bytes())
}

func (s *Server) handleClientCSV(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	id, _ := strconv.ParseInt(strings.TrimSpace(r.URL.Query().Get("cliente")), 10, 64)
	name := strings.TrimSpace(r.URL.Query().Get("nome"))
	if id <= 0 && name == "" {
		http.Error(w, "informe o cliente", http.StatusBadRequest)
		return
	}
	data, err := s.buildClientReport(r.Context(), id, name)
	if err != nil {
		http.Error(w, "não foi possível montar o cliente", http.StatusInternalServerError)
		return
	}
	var buf bytes.Buffer
	buf.WriteString("\xEF\xBB\xBF")
	out := csv.NewWriter(&buf)
	out.Comma = ';'
	out.Write([]string{"Data", "Rota", "Motorista", "Cliente", "Endereço", "Situação", "Pagamento", "Dinheiro (R$)", "Caixas deixadas", "Caixas recolhidas", "Telas 25", "Telas 30", "Faltou", "Devolução", "Obs. do cliente", "Obs. da entrega", "Chegada", "Entrega", "Telas à noite"})
	for _, visit := range data.Visits {
		stop := visit.Stop
		out.Write([]string{
			reportDate(visit.Started),
			visit.RouteName,
			visit.Device,
			stop.Name,
			stop.Address,
			paymentState(stop),
			paymentMethodLabel(stop),
			moneyCSV(stop.Cash),
			fmt.Sprintf("%d", stop.BoxesLeft),
			fmt.Sprintf("%d", stop.BoxesBack),
			fmt.Sprintf("%d", stop.Tray25),
			fmt.Sprintf("%d", stop.Tray30),
			stop.Missing,
			stop.Returned,
			clientObservation(stop),
			strings.Join(deliveryLines(stop), " · "),
			reportClock(stop.Stopped),
			deliveryLine(stop),
			stop.nightReport(),
		})
	}
	out.Flush()
	if err := out.Error(); err != nil {
		http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
		return
	}
	writeCSV(w, buf.Bytes(), "cliente-"+safeFilename(data.Name)+"-"+time.Now().Format("2006-01-02")+".csv")
}

func safeFilename(name string) string {
	name = strings.ToLower(strings.TrimSpace(name))
	var b strings.Builder
	for _, r := range name {
		if (r >= 'a' && r <= 'z') || (r >= '0' && r <= '9') {
			b.WriteRune(r)
		} else if r == ' ' || r == '-' || r == '_' {
			b.WriteByte('-')
		}
	}
	out := strings.Trim(b.String(), "-")
	if out == "" {
		return "sem-nome"
	}
	return out
}
