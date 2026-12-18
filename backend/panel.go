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

//go:embed web/navigation.html
var navigationHTML string

//go:embed web/painel.html
var painelHTML string

//go:embed web/acompanhar.html
var acompanharHTML []byte

//go:embed web/app.css
var appCSS []byte

//go:embed web/app.js
var appJS []byte

var painelTmpl = template.Must(template.New("painel").Funcs(template.FuncMap{
	"money":       money,
	"stamp":       stamp,
	"status":      statusLabel,
	"night":       nightLabel,
	"state":       stateLabel,
	"statusClass": statusClass,
	"container":   containerLine,
}).Parse(painelHTML + navigationHTML))

type panelData struct {
	Cards         []panelCard
	Selected      *panelCard
	Drivers       int
	ActiveDrivers int
	TotalStops    int
	DoneStops     int
	Containers    int
	Receipts      int
	Cash          int64
	At            string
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
	MapEmbed string
	GPS      string
	Ago      string
	State    string
	Selected bool
}

type mapPayload struct {
	Has   bool   `json:"has"`
	Embed string `json:"embed,omitempty"`
	Link  string `json:"link,omitempty"`
	Label string `json:"label,omitempty"`
	GPS   string `json:"gps,omitempty"`
}

type panelResponse struct {
	Stats    string     `json:"stats"`
	Side     string     `json:"side"`
	Map      mapPayload `json:"map"`
	Online   int        `json:"online"`
	Selected string     `json:"selected,omitempty"`
	Revision int64      `json:"revision"`
}

func (s *Server) buildPanel(ctx context.Context, selectedDevice string, selectedID int64) (panelData, error) {
	rows, err := s.store.List(ctx)
	if err != nil {
		return panelData{}, err
	}
	data := panelData{At: time.Now().Format("02/01 15:04:05")}
	drivers := map[string]struct{}{}
	active := map[string]struct{}{}
	now := time.Now()
	for _, row := range rows {
		if row.Route.State == "done" && !sameDay(row.Updated, now) {
			continue
		}
		done := 0
		var cash int64
		for _, stop := range row.Route.Stops {
			if stop.Status == "done" || stop.Status == "partial" {
				done++
			}
			cash += stop.Cash
			data.TotalStops++
			data.Containers += int(stop.BoxesLeft + stop.Tray25 + stop.Tray30)
			if stop.Cash > 0 {
				data.Receipts++
			}
		}
		data.DoneStops += done
		recent := row.Updated > 0 && now.Sub(time.Unix(row.Updated, 0)) <= 2*time.Minute
		card := panelCard{
			Device:   row.Device,
			Route:    row.Route,
			Updated:  row.Updated,
			Done:     done,
			Cash:     cash,
			Location: row.Route.Location,
			Live:     row.Route.State != "done" && recent,
			State:    stateLabel(row.Route.State),
			Ago:      relativeTime(row.Updated),
		}
		if row.Route.Location != nil {
			card.MapURL = fmt.Sprintf("https://www.google.com/maps?q=%.6f,%.6f", row.Route.Location.Lat, row.Route.Location.Lon)
			card.MapEmbed = embedURL(row.Route.Location)
			card.GPS = fmt.Sprintf("%.5f, %.5f", row.Route.Location.Lat, row.Route.Location.Lon)
		}
		if card.Live {
			q := url.Values{}
			q.Set("motorista", row.Device)
			q.Set("rota", fmt.Sprintf("%d", row.Route.ID))
			card.LiveURL = "/acompanhar?" + q.Encode()
			active[row.Device] = struct{}{}
		}
		data.Cards = append(data.Cards, card)
		data.Cash += cash
		drivers[row.Device] = struct{}{}
	}
	sort.SliceStable(data.Cards, func(i, j int) bool {
		return data.Cards[i].Updated > data.Cards[j].Updated
	})
	data.Drivers = len(drivers)
	data.ActiveDrivers = len(active)

	index := -1
	for i := range data.Cards {
		if data.Cards[i].Device == selectedDevice && data.Cards[i].Route.ID == selectedID {
			index = i
			break
		}
	}
	if index < 0 {
		for i := range data.Cards {
			if data.Cards[i].Live {
				index = i
				break
			}
		}
	}
	if index < 0 && len(data.Cards) > 0 {
		index = 0
	}
	if index >= 0 {
		data.Cards[index].Selected = true
		data.Selected = &data.Cards[index]
	}
	return data, nil
}

func (s *Server) renderPage(data panelData) ([]byte, error) {
	var buf bytes.Buffer
	if err := painelTmpl.ExecuteTemplate(&buf, "painel", data); err != nil {
		return nil, err
	}
	return buf.Bytes(), nil
}

func (s *Server) renderFragment(data panelData, name string) (string, error) {
	var buf bytes.Buffer
	if err := painelTmpl.ExecuteTemplate(&buf, name, data); err != nil {
		return "", err
	}
	return buf.String(), nil
}

func (s *Server) mapPayload(data panelData) mapPayload {
	if data.Selected == nil {
		return mapPayload{Has: false}
	}
	card := data.Selected
	if card.Location == nil {
		return mapPayload{Has: false, Label: card.Route.Name}
	}
	return mapPayload{
		Has:   true,
		Embed: card.MapEmbed,
		Link:  card.MapURL,
		Label: card.Route.Name,
		GPS:   card.GPS,
	}
}

func embedURL(loc *Location) string {
	if loc == nil {
		return ""
	}
	bbox := fmt.Sprintf("%.5f,%.5f,%.5f,%.5f", loc.Lon-0.008, loc.Lat-0.005, loc.Lon+0.008, loc.Lat+0.005)
	q := url.Values{}
	q.Set("bbox", bbox)
	q.Set("layer", "mapnik")
	q.Set("marker", fmt.Sprintf("%.6f,%.6f", loc.Lat, loc.Lon))
	return "https://www.openstreetmap.org/export/embed.html?" + q.Encode()
}

func sameDay(unix int64, now time.Time) bool {
	if unix <= 0 {
		return false
	}
	t := time.Unix(unix, 0).Local()
	y1, m1, d1 := t.Date()
	y2, m2, d2 := now.Local().Date()
	return y1 == y2 && m1 == m2 && d1 == d2
}

func relativeTime(unix int64) string {
	if unix <= 0 {
		return "—"
	}
	diff := time.Since(time.Unix(unix, 0))
	if diff < 0 {
		diff = 0
	}
	switch {
	case diff < 15*time.Second:
		return "agora"
	case diff < time.Minute:
		return fmt.Sprintf("há %ds", int(diff.Seconds()))
	case diff < time.Hour:
		return fmt.Sprintf("há %dmin", int(diff.Minutes()))
	case diff < 24*time.Hour:
		return fmt.Sprintf("há %dh", int(diff.Hours()))
	default:
		return time.Unix(unix, 0).Local().Format("02/01")
	}
}

func containerLine(s Stop) string {
	parts := []string{}
	if s.BoxesLeft > 0 {
		parts = append(parts, fmt.Sprintf("%d cx", s.BoxesLeft))
	}
	if s.Tray25 > 0 {
		parts = append(parts, fmt.Sprintf("%d t25", s.Tray25))
	}
	if s.Tray30 > 0 {
		parts = append(parts, fmt.Sprintf("%d t30", s.Tray30))
	}
	if s.BoxesBack > 0 {
		parts = append(parts, fmt.Sprintf("%d cx recolhidas", s.BoxesBack))
	}
	if len(parts) == 0 {
		return "Sem embalagens"
	}
	return join(parts, " · ")
}

func join(parts []string, sep string) string {
	out := ""
	for i, p := range parts {
		if i > 0 {
			out += sep
		}
		out += p
	}
	return out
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

func statusClass(s string) string {
	switch s {
	case "done":
		return "done"
	case "partial":
		return "partial"
	case "pending":
		return "pending"
	case "closed", "failed":
		return "closed"
	case "later":
		return "later"
	default:
		return "pending"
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
