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
	"paymentStatus": paymentState,
	"paymentClass":  paymentStateClass,
	"paymentMethod": paymentMethodLabel,
	"deliveryLine":  deliveryLine,
	"arrivalClock":  arrivalClock,
	"night":         nightLabel,
	"inc":           func(i int) int { return i + 1 },
	"today":         todayLabel,
}).Parse(clientHTML + navigationHTML))

type clientVisit struct {
	Device    string
	RouteID   int64
	RouteName string
	Started   int64
	Updated   int64
	Stop      Stop
}

type clientReport struct {
	Name, Search, CSVURL string
	Selected, All        bool
	Count, Days          int
	Options              []*clientHistory
	Groups               []*clientHistory
}

type clientHistory struct {
	Name, Address, URL, AllURL                 string
	Addresses                                  []clientAddress
	Visits                                     []clientVisit
	Cash, BoxesLeft, BoxesBack, Tray25, Tray30 int64
	First, Last                                int64
	Days                                       int
	Multiple                                   bool
}

type clientAddress struct {
	Address, URL string
}

func clientLink(name, address string, byAddress bool) string {
	q := url.Values{"nome": {strings.TrimSpace(name)}}
	if byAddress {
		q.Set("endereco", strings.TrimSpace(address))
	}
	return "/relatorios/cliente?" + q.Encode()
}

func clientURL(s Stop) string { return clientLink(s.Name, "", false) }

func (h *clientHistory) addAddress(address string) {
	address = strings.TrimSpace(address)
	for _, existing := range h.Addresses {
		if normalizeName(existing.Address) == normalizeName(address) {
			return
		}
	}
	h.Addresses = append(h.Addresses, clientAddress{Address: address, URL: clientLink(h.Name, address, true)})
	if h.Address == "" {
		h.Address = address
	}
	h.Multiple = len(h.Addresses) > 1
}

func (h *clientHistory) addVisit(v clientVisit) {
	h.Visits = append(h.Visits, v)
	h.Cash += v.Stop.Cash
	h.BoxesLeft += v.Stop.BoxesLeft
	h.BoxesBack += v.Stop.BoxesBack
	h.Tray25 += v.Stop.Tray25
	h.Tray30 += v.Stop.Tray30
	if h.First == 0 || v.Started < h.First {
		h.First = v.Started
	}
	if v.Started > h.Last {
		h.Last = v.Started
	}
}

// Cada parada entra uma vez, independentemente do dia, da rota e do motorista.
// IDs do Android são locais e registros antigos podem não ter endereço.
func (s *Server) buildClientReport(ctx context.Context, query url.Values) (clientReport, error) {
	rows, err := s.store.List(ctx)
	if err != nil {
		return clientReport{}, err
	}
	directory, err := s.store.directory(ctx)
	if err != nil {
		return clientReport{}, err
	}
	id, _ := strconv.ParseInt(strings.TrimSpace(query.Get("cliente")), 10, 64)
	name := strings.TrimSpace(query.Get("nome"))
	address := strings.TrimSpace(query.Get("endereco"))
	all := query.Get("todos") == "1" && name == "" && id <= 0
	byAddress := query.Has("endereco") && name != ""
	data := clientReport{Name: name, Search: strings.TrimSpace(query.Get("busca")), Selected: all || id > 0 || name != "", All: all}
	params := url.Values{}
	switch {
	case all:
		data.Name = "Todos os clientes"
		params.Set("todos", "1")
	case name != "":
		params.Set("nome", name)
		if byAddress {
			params.Set("endereco", address)
		}
	case id > 0:
		params.Set("cliente", strconv.FormatInt(id, 10))
	}
	data.CSVURL = "/relatorios/cliente.csv?" + params.Encode()
	clients := make(map[string]*clientHistory)
	get := func(n string) *clientHistory {
		key := normalizeName(n)
		if clients[key] == nil {
			clients[key] = &clientHistory{Name: strings.TrimSpace(n), URL: clientLink(n, "", false)}
		}
		return clients[key]
	}
	for _, c := range directory {
		get(c.Name).addAddress(c.Address)
	}
	if name != "" {
		get(name)
	}
	days := make(map[string]bool)
	for _, row := range rows {
		started := routeStarted(row.Route, row.Updated)
		for _, stop := range row.Route.Stops {
			if name != "" && normalizeName(stop.Name) != normalizeName(name) {
				continue
			}
			if name == "" && id > 0 && stop.Client != id {
				continue
			}
			h := get(stop.Name)
			h.addAddress(stop.Address)
			if byAddress && normalizeName(stop.Address) != normalizeName(address) {
				continue
			}
			h.addVisit(clientVisit{Device: row.Device, RouteID: row.Route.ID, RouteName: row.Route.Name, Started: started, Updated: row.Updated, Stop: stop})
			days[reportDate(started)] = true
			data.Count++
		}
	}
	data.Days = len(days)
	for key, h := range clients {
		if !data.Selected {
			data.Options = append(data.Options, h)
			continue
		}
		if name != "" && key != normalizeName(name) || name == "" && len(h.Visits) == 0 {
			continue
		}
		if byAddress {
			h.Address = address
			h.AllURL = h.URL
			h.Multiple = false
		}
		sort.SliceStable(h.Visits, func(i, j int) bool { return h.Visits[i].Started > h.Visits[j].Started })
		prev := ""
		for _, v := range h.Visits {
			if day := reportDate(v.Started); day != prev {
				h.Days++
				prev = day
			}
		}
		data.Groups = append(data.Groups, h)
	}
	for _, list := range [][]*clientHistory{data.Options, data.Groups} {
		sort.Slice(list, func(i, j int) bool { return normalizeName(list[i].Name) < normalizeName(list[j].Name) })
	}
	if !all && name == "" && len(data.Groups) == 1 {
		data.Name = data.Groups[0].Name
	}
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
	data, err := s.buildClientReport(r.Context(), r.URL.Query())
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
	if id <= 0 && name == "" && r.URL.Query().Get("todos") != "1" {
		http.Error(w, "informe o cliente", http.StatusBadRequest)
		return
	}
	data, err := s.buildClientReport(r.Context(), r.URL.Query())
	if err != nil {
		http.Error(w, "não foi possível montar o cliente", http.StatusInternalServerError)
		return
	}
	var buf bytes.Buffer
	buf.WriteString("\xEF\xBB\xBF")
	out := csv.NewWriter(&buf)
	out.Comma = ';'
	out.Write([]string{"Data", "Rota", "Motorista", "Cliente", "Endereço", "Situação", "Pagamento", "Dinheiro (R$)", "Caixas deixadas", "Caixas recolhidas", "Telas 25", "Telas 30", "Faltou", "Devolução", "Obs. do cliente", "Obs. da entrega", "Chegada", "Entrega", "Telas à noite", "Situação da entrega", "Caixas da fábrica"})
	for _, group := range data.Groups {
		for _, visit := range group.Visits {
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
				stop.ClientNote,
				stop.Note,
				reportClock(stop.Stopped),
				deliveryLine(stop),
				stop.nightReport(),
				statusLabel(stop.Status),
				factoryBoxes(stop),
			})
		}
	}
	out.Flush()
	if err := out.Error(); err != nil {
		http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
		return
	}
	writeCSV(w, buf.Bytes(), "cliente-"+safeFilename(data.Name)+"-"+time.Now().Format("2006-01-02")+".csv")
}

func factoryBoxes(s Stop) string {
	if !s.LoadConfirmed && s.LoadedCaixa == 0 {
		return ""
	}
	return strconv.FormatInt(s.LoadedCaixa, 10)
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
