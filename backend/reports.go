package main

import (
	"bytes"
	"context"
	_ "embed"
	"fmt"
	"html/template"
	"net/url"
	"sort"
	"strings"
	"time"
)

//go:embed web/relatorios.html
var reportsHTML string

var reportsTmpl = template.Must(template.New("relatorios").Funcs(template.FuncMap{
	"money":         money,
	"stamp":         stamp,
	"stampFull":     stampFull,
	"status":        statusLabel,
	"night":         nightLabel,
	"state":         stateLabel,
	"stateClass":    reportStateClass,
	"statusClass":   statusClass,
	"container":     containerLine,
	"reportURL":     reportURL,
	"upper":         strings.ToUpper,
	"inc":           func(i int) int { return i + 1 },
	"msDate":        reportDate,
	"msClock":       reportClock,
	"routeDate":     routeDate,
	"routeClock":    routeClock,
	"paymentStatus": paymentState,
	"paymentClass":  paymentStateClass,
	"paymentMethod": paymentMethodLabel,
	"clientObs":     clientObservation,
	"deliveryLine":  deliveryLine,
	"deliveryLines": deliveryLines,
	"arrivalClock":  arrivalClock,
	"orderedStops":  attendanceOrderedStops,
	"today":         todayLabel,
	"clientURL":     clientURL,
}).Parse(reportsHTML + navigationHTML))

type reportData struct {
	Stats         reportStats
	Rows          []reportRow
	PrintRows     []reportRow
	Selected      *reportRow
	Discrepancies []deliveryDiscrepancy
	Filter        string
	Filters       []filterLink
	Tab           string
	Methods       []methodStat
	At            string
	Day           string
	TodayISO      string
	AutoPrint     bool
	DayPreview    bool
	PrintDate     string
}

type reportStats struct {
	Trips        int
	DoneTrips    int
	ActiveTrips  int
	Stops        int
	DoneStops    int
	PartialStops int
	PendingStops int
	Cash         int64
	Receipts     int
	Points       int
	Containers   int
}

type reportRow struct {
	Device    string
	Route     Route
	Updated   int64
	Done      int
	Total     int
	Partial   int
	Pending   int
	Cash      int64
	Points    int
	Versions  int
	Changes   int
	BoxesLeft int
	BoxesBack int
	Tray25    int
	Tray30    int
	State     string
	StateKey  string
	Selected  bool
}

type filterLink struct {
	Label  string
	Href   string
	Active bool
}

type methodStat struct {
	Label string
	Count int
	Cash  int64
}

func (s *Server) buildReport(ctx context.Context, tab, filter, day, device string, id int64) (reportData, error) {
	rows, err := s.store.List(ctx)
	if err != nil {
		return reportData{}, err
	}
	counts, err := s.store.PointCounts(ctx)
	if err != nil {
		return reportData{}, err
	}
	versions, err := s.store.VersionCounts(ctx)
	if err != nil {
		return reportData{}, err
	}
	changes, err := s.store.EventCounts(ctx)
	if err != nil {
		return reportData{}, err
	}
	if tab != "caixas" {
		tab = "viagens"
	}
	now := time.Now()
	data := reportData{
		Tab:      tab,
		Filter:   filter,
		Day:      normalizeReportDay(day),
		TodayISO: now.Format("2006-01-02"),
		At:       now.Format("02/01 15:04"),
	}
	all := make([]reportRow, 0, len(rows))
	for _, row := range rows {
		r := reportRow{
			Device:   row.Device,
			Route:    row.Route,
			Updated:  row.Updated,
			Points:   counts[pointKey(row.Device, row.Route.ID)],
			Versions: versions[pointKey(row.Device, row.Route.ID)],
			Changes:  changes[pointKey(row.Device, row.Route.ID)],
			State:    stateLabel(row.Route.State),
			StateKey: reportStateClass(row.Route.State),
			Total:    len(row.Route.Stops),
		}
		for _, stop := range row.Route.Stops {
			switch stop.Status {
			case "done":
				r.Done++
			case "partial":
				r.Done++
				r.Partial++
			case "pending", "later", "closed", "failed":
				r.Pending++
			}
			r.Cash += stop.Cash
			r.BoxesLeft += int(stop.BoxesLeft)
			r.BoxesBack += int(stop.BoxesBack)
			r.Tray25 += int(stop.Tray25)
			r.Tray30 += int(stop.Tray30)
			if stop.Cash > 0 {
				data.Stats.Receipts++
			}
			method := stop.PaymentSummary()
			if method == "" && stop.Cash > 0 {
				method = "Não informado"
			}
			if method != "" {
				found := false
				for i := range data.Methods {
					if data.Methods[i].Label == method {
						data.Methods[i].Count++
						data.Methods[i].Cash += stop.Cash
						found = true
						break
					}
				}
				if !found {
					data.Methods = append(data.Methods, methodStat{Label: method, Count: 1, Cash: stop.Cash})
				}
			}
		}
		data.Stats.Stops += r.Total
		data.Stats.DoneStops += r.Done
		data.Stats.PartialStops += r.Partial
		data.Stats.PendingStops += r.Pending
		data.Stats.Cash += r.Cash
		data.Stats.Points += r.Points
		data.Stats.Containers += r.BoxesLeft + r.Tray25 + r.Tray30
		all = append(all, r)
	}
	data.Stats.Trips = len(all)
	for _, r := range all {
		if r.StateKey == "done" {
			data.Stats.DoneTrips++
		}
	}
	data.Stats.ActiveTrips = data.Stats.Trips - data.Stats.DoneTrips

	sort.SliceStable(all, func(i, j int) bool { return all[i].Updated > all[j].Updated })
	sort.SliceStable(data.Methods, func(i, j int) bool {
		if data.Methods[i].Count == data.Methods[j].Count {
			return data.Methods[i].Label < data.Methods[j].Label
		}
		return data.Methods[i].Count > data.Methods[j].Count
	})

	seen := map[string]struct{}{}
	data.Filters = append(data.Filters, filterLink{
		Label:  "Todas",
		Href:   reportURL(tab, "", data.Day, "", 0),
		Active: filter == "",
	})
	for _, r := range all {
		if data.Day != "" && routeDayKey(r.Route, r.Updated) != data.Day {
			continue
		}
		key := filterLabel(r.Route.Name)
		if _, ok := seen[key]; ok {
			continue
		}
		seen[key] = struct{}{}
		data.Filters = append(data.Filters, filterLink{
			Label:  key,
			Href:   reportURL(tab, r.Route.Name, data.Day, "", 0),
			Active: filter != "" && strings.EqualFold(filter, r.Route.Name),
		})
		if len(data.Filters) >= 7 {
			break
		}
	}

	needle := strings.ToLower(strings.TrimSpace(filter))
	for _, r := range all {
		if needle != "" && !strings.Contains(strings.ToLower(r.Route.Name+" "+r.Device), needle) {
			continue
		}
		if data.Day != "" && routeDayKey(r.Route, r.Updated) != data.Day {
			continue
		}
		data.Rows = append(data.Rows, r)
	}
	for i := range data.Rows {
		if data.Rows[i].Device == device && data.Rows[i].Route.ID == id {
			data.Selected = &data.Rows[i]
			break
		}
	}
	data.PrintRows = append([]reportRow(nil), data.Rows...)
	sort.SliceStable(data.PrintRows, func(i, j int) bool {
		a := routeStarted(data.PrintRows[i].Route, data.PrintRows[i].Updated)
		b := routeStarted(data.PrintRows[j].Route, data.PrintRows[j].Updated)
		if a != b {
			return a < b
		}
		return data.PrintRows[i].Updated < data.PrintRows[j].Updated
	})
	if data.Day != "" {
		if parsed, err := time.ParseInLocation("2006-01-02", data.Day, time.Local); err == nil {
			data.PrintDate = parsed.Format("02/01/2006")
		}
	} else if len(data.Rows) > 0 {
		first, last := routeStarted(data.Rows[0].Route, data.Rows[0].Updated), routeStarted(data.Rows[0].Route, data.Rows[0].Updated)
		for _, row := range data.Rows[1:] {
			started := routeStarted(row.Route, row.Updated)
			if started < first {
				first = started
			}
			if started > last {
				last = started
			}
		}
		data.PrintDate = reportDate(first)
		if reportDate(first) != reportDate(last) {
			data.PrintDate += " a " + reportDate(last)
		}
	} else {
		data.PrintDate = todayLabel()
	}
	if data.Selected == nil && len(data.Rows) > 0 {
		data.Selected = &data.Rows[0]
	}
	if data.Selected != nil {
		data.Selected.Selected = true
		data.Discrepancies = deliveryDiscrepancies(data.Selected.Route.Stops)
	}
	return data, nil
}

type deliveryDiscrepancy struct {
	Name, Reason string
	At           int64
}

func deliveryDiscrepancies(stops []Stop) []deliveryDiscrepancy {
	var result []deliveryDiscrepancy
	for _, stop := range stops {
		var reasons []string
		switch stop.Status {
		case "partial", "done":
			if stop.Status == "partial" {
				reason := "Entrega parcial"
				if missing := strings.TrimSpace(stop.Missing); missing != "" {
					reason += " · Faltou: " + missing
				}
				reasons = append(reasons, reason)
			}
			if paymentState(stop) == "Pendente" {
				reasons = append(reasons, "Pagamento pendente")
			}
		case "closed", "failed":
			reasons = append(reasons, statusLabel(stop.Status))
		}
		if returned := strings.TrimSpace(stop.Returned); returned != "" {
			reasons = append(reasons, "Devolução: "+returned)
		}
		if len(reasons) > 0 {
			result = append(result, deliveryDiscrepancy{Name: stop.Name, Reason: strings.Join(reasons, " · "), At: attendanceTime(stop)})
		}
	}
	sort.SliceStable(result, func(i, j int) bool { return result[i].At > result[j].At })
	return result
}

func (s *Server) renderReports(data reportData) ([]byte, error) {
	var buf bytes.Buffer
	if err := reportsTmpl.ExecuteTemplate(&buf, "relatorios", data); err != nil {
		return nil, err
	}
	return buf.Bytes(), nil
}

func reportURL(tab, filter, day, device string, id any) string {
	var routeID int64
	switch v := id.(type) {
	case int:
		routeID = int64(v)
	case int64:
		routeID = v
	case float64:
		routeID = int64(v)
	}
	q := url.Values{}
	q.Set("aba", tab)
	if filter != "" {
		q.Set("filtro", filter)
	}
	if day != "" {
		q.Set("dia", day)
	}
	if device != "" && routeID > 0 {
		q.Set("motorista", device)
		q.Set("rota", fmt.Sprintf("%d", routeID))
	}
	return "/relatorios?" + q.Encode()
}

func normalizeReportDay(day string) string {
	day = strings.TrimSpace(day)
	if day == "" {
		return ""
	}
	if _, err := time.ParseInLocation("2006-01-02", day, time.Local); err != nil {
		return ""
	}
	return day
}

func routeDayKey(route Route, updated int64) string {
	started := routeStarted(route, updated)
	if started <= 0 {
		return ""
	}
	return time.UnixMilli(started).Local().Format("2006-01-02")
}

func filterLabel(name string) string {
	name = strings.TrimSpace(strings.TrimPrefix(name, "Entregas •"))
	if name == "" {
		return "Sem nome"
	}
	return name
}

func stampFull(ms int64) string {
	if ms <= 0 {
		return "—"
	}
	return time.UnixMilli(ms).Local().Format("02/01/2006 15:04:05")
}

func reportStateClass(state string) string {
	switch state {
	case "done":
		return "done"
	case "active":
		return "active"
	case "interrupted":
		return "interrupted"
	default:
		return "active"
	}
}
