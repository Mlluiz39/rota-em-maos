package main

import (
	"bytes"
	"context"
	_ "embed"
	"fmt"
	"html/template"
	"net/url"
	"sort"
	"time"
)

//go:embed web/painel.html
var painelHTML string

//go:embed web/acompanhar.html
var acompanharHTML []byte

var painelTmpl = template.Must(template.New("painel").Funcs(template.FuncMap{
	"money":       money,
	"stamp":       stamp,
	"stampMillis": stampMillis,
	"status":      statusLabel,
	"night":       nightLabel,
	"state":       stateLabel,
}).Parse(painelHTML))

type panelData struct {
	Cards   []panelCard
	Total   int
	Drivers int
	Cash    int64
	At      string
}

type panelCard struct {
	Device   string
	Route    Route
	Updated  int64
	Done     int
	Cash     int64
	Location *Location
	Live     bool
	LiveURL  string
	MapURL   string
	State    string
}

func (s *Server) buildPanel(ctx context.Context) (panelData, error) {
	rows, err := s.store.List(ctx)
	if err != nil {
		return panelData{}, err
	}
	data := panelData{At: time.Now().Format("02/01 15:04:05")}
	drivers := map[string]struct{}{}
	for _, row := range rows {
		done := 0
		var cash int64
		for _, stop := range row.Route.Stops {
			if stop.Status == "done" || stop.Status == "partial" {
				done++
			}
			cash += stop.Cash
		}
		card := panelCard{
			Device:   row.Device,
			Route:    row.Route,
			Updated:  row.Updated,
			Done:     done,
			Cash:     cash,
			Location: row.Route.Location,
			State:    stateLabel(row.Route.State),
			Live:     row.Route.State != "done",
		}
		if row.Route.Location != nil {
			card.MapURL = fmt.Sprintf("https://www.google.com/maps?q=%.6f,%.6f", row.Route.Location.Lat, row.Route.Location.Lon)
		}
		if card.Live {
			q := url.Values{}
			q.Set("motorista", row.Device)
			q.Set("rota", fmt.Sprintf("%d", row.Route.ID))
			card.LiveURL = "/acompanhar?" + q.Encode()
		}
		data.Cards = append(data.Cards, card)
		data.Cash += cash
		drivers[row.Device] = struct{}{}
	}
	sort.SliceStable(data.Cards, func(i, j int) bool {
		return data.Cards[i].Updated > data.Cards[j].Updated
	})
	data.Total = len(data.Cards)
	data.Drivers = len(drivers)
	return data, nil
}

func (s *Server) renderCards(ctx context.Context) ([]byte, error) {
	data, err := s.buildPanel(ctx)
	if err != nil {
		return nil, err
	}
	var buf bytes.Buffer
	if err := painelTmpl.ExecuteTemplate(&buf, "cards", data); err != nil {
		return nil, err
	}
	return buf.Bytes(), nil
}

func (s *Server) renderPanel(w *bytes.Buffer, data panelData) error {
	return painelTmpl.ExecuteTemplate(w, "painel", data)
}

func money(cents int64) string {
	return fmt.Sprintf("R$ %d,%02d", cents/100, cents%100)
}

func stamp(seconds int64) string {
	if seconds <= 0 {
		return "—"
	}
	return time.Unix(seconds, 0).Local().Format("02/01 15:04")
}

func stampMillis(ms int64) string {
	if ms <= 0 {
		return "—"
	}
	return time.UnixMilli(ms).Local().Format("02/01 15:04")
}

func statusLabel(s string) string {
	switch s {
	case "done":
		return "Entregue"
	case "partial":
		return "Parcial"
	case "pending":
		return "Pendente"
	case "failed":
		return "Não entregue"
	case "closed":
		return "Fechado"
	case "later":
		return "Voltar depois"
	default:
		return "—"
	}
}

func nightLabel(n int) string {
	switch n {
	case -1:
		return "—"
	case 1:
		return "Sim"
	case 0:
		return "Não"
	default:
		return "—"
	}
}

func stateLabel(s string) string {
	switch s {
	case "done":
		return "Finalizada"
	case "active":
		return "Em andamento"
	case "interrupted":
		return "Interrompida"
	case "planned":
		return "Planejada"
	default:
		return s
	}
}
