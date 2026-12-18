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
	ID        int64
	Name      string
	Address   string
	Visits    []clientVisit
	Cash      int64
	BoxesLeft int64
	BoxesBack int64
	Tray25    int64
	Tray30    int64
	First     int64
	Last      int64
	CSVURL    string
	AllURL    string
	Search    string
	Options   []clientOption
	Selected  bool
	Multiple  bool
}

type clientOption struct {
	Name, Address, URL string
	Count              int
}

func clientLink(name, address string, byAddress bool) string {
	q := url.Values{"nome": {strings.TrimSpace(name)}}
	if byAddress {
		q.Set("endereco", strings.TrimSpace(address))
	}
	return "/relatorios/cliente?" + q.Encode()
}

func clientURL(s Stop) string {
	return clientLink(s.Name, s.Address, true)
}

// Os IDs locais do Android podem se repetir em aparelhos diferentes.
// A PWA e os registros antigos também podem vir sem ID.
func clientOptions(rows []StoredRoute, directory []directoryClient) []clientOption {
	entries := make(map[[2]string]*clientOption)
	add := func(name, address string, visits int) {
		key := [2]string{normalizeName(name), normalizeName(address)}
		if key[0] == "" {
			return
		}
		if entries[key] == nil {
			entries[key] = &clientOption{Name: strings.TrimSpace(name), Address: strings.TrimSpace(address), URL: clientLink(name, address, true)}
		}
		entries[key].Count += visits
	}
	for _, c := range directory {
		add(c.Name, c.Address, 0)
	}
	for _, row := range rows {
		for _, stop := range row.Route.Stops {
			add(stop.Name, stop.Address, 1)
		}
	}
	options := make([]clientOption, 0, len(entries))
	for _, item := range entries {
		options = append(options, *item)
	}
	sort.Slice(options, func(i, j int) bool {
		a, b := options[i], options[j]
		if normalizeName(a.Name) == normalizeName(b.Name) {
			return normalizeName(a.Address) < normalizeName(b.Address)
		}
		return normalizeName(a.Name) < normalizeName(b.Name)
	})
	return options
}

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
	byAddress := query.Has("endereco")
	data := clientReport{ID: id, Name: name, Search: strings.TrimSpace(query.Get("busca")), Selected: id > 0 || name != ""}
	options := clientOptions(rows, directory)
	if !data.Selected {
		data.Options = options
		return data, nil
	}
	params := url.Values{"nome": {name}}
	if name == "" {
		params.Set("cliente", strconv.FormatInt(id, 10))
	}
	if byAddress {
		params.Set("endereco", address)
		data.Address = address
	}
	data.CSVURL = "/relatorios/cliente.csv?" + params.Encode()
	addresses := 0
	for _, option := range options {
		if normalizeName(option.Name) == normalizeName(name) {
			addresses++
		}
	}
	if addresses > 1 {
		if byAddress {
			data.AllURL = clientLink(name, "", false)
		} else {
			data.Multiple = true
		}
	}
	for _, row := range rows {
		for _, stop := range row.Route.Stops {
			if name != "" {
				if normalizeName(stop.Name) != normalizeName(name) {
					continue
				}
			} else if stop.Client != id {
				continue
			}
			if byAddress && normalizeName(stop.Address) != normalizeName(address) {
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
			if !data.Multiple && data.Address == "" && strings.TrimSpace(stop.Address) != "" {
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
	if id <= 0 && name == "" {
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
			stop.ClientNote,
			stop.Note,
			reportClock(stop.Stopped),
			deliveryLine(stop),
			stop.nightReport(),
			statusLabel(stop.Status),
			factoryBoxes(stop),
		})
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
