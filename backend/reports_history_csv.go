package main

import (
	"bytes"
	"encoding/csv"
	"fmt"
	"net/http"
	"time"
)

func (s *Server) handlePointsCSV(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	device, id, err := routeQuery(r)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	row, err := s.store.Get(r.Context(), device, id)
	if err != nil {
		http.Error(w, "rota não encontrada", http.StatusNotFound)
		return
	}
	points, err := s.store.Points(r.Context(), device, id)
	if err != nil {
		http.Error(w, "não foi possível ler os pontos", http.StatusInternalServerError)
		return
	}
	var buf bytes.Buffer
	buf.WriteString("\xEF\xBB\xBF")
	out := csv.NewWriter(&buf)
	out.Comma = ';'
	out.Write([]string{"Motorista", "Viagem", "ID", "Data", "Latitude", "Longitude", "Recebido"})
	for _, p := range points {
		out.Write([]string{
			device,
			row.Route.Name,
			formatID(id),
			time.UnixMilli(p.Time).Local().Format("02/01/2006 15:04:05"),
			formatCoord(p.Lat),
			formatCoord(p.Lon),
			time.Unix(p.Received, 0).Local().Format("02/01/2006 15:04:05"),
		})
	}
	out.Flush()
	if err := out.Error(); err != nil {
		http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
		return
	}
	writeCSV(w, buf.Bytes(), "pontos-saintdeni-"+time.Now().Format("2006-01-02")+".csv")
}

func (s *Server) handleHistoryCSV(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	var (
		device string
		id     int64
		events []stopEvent
		err    error
	)
	if r.URL.Query().Get("motorista") != "" || r.URL.Query().Get("rota") != "" {
		device, id, err = routeQuery(r)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
	}
	events, err = s.store.AllStopEvents(r.Context(), device, id, 20000)
	if err != nil {
		http.Error(w, "não foi possível ler o histórico", http.StatusInternalServerError)
		return
	}
	names := map[string]string{}
	if rows, err := s.store.List(r.Context()); err == nil {
		for _, row := range rows {
			names[pointKey(row.Device, row.Route.ID)] = row.Route.Name
		}
	}
	var buf bytes.Buffer
	buf.WriteString("\xEF\xBB\xBF")
	out := csv.NewWriter(&buf)
	out.Comma = ';'
	out.Write([]string{"Data", "Motorista", "Viagem", "ID", "Cliente", "Campo", "Antes", "Depois"})
	for i := len(events) - 1; i >= 0; i-- {
		e := events[i]
		out.Write([]string{
			time.Unix(e.Received, 0).Local().Format("02/01/2006 15:04:05"),
			e.Device,
			names[pointKey(e.Device, e.RouteID)],
			formatID(e.RouteID),
			e.Name,
			e.Field,
			e.Before,
			e.After,
		})
	}
	out.Flush()
	if err := out.Error(); err != nil {
		http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
		return
	}
	writeCSV(w, buf.Bytes(), "historico-saintdeni-"+time.Now().Format("2006-01-02")+".csv")
}

func formatID(id int64) string {
	return fmt.Sprintf("%d", id)
}

func formatCoord(v float64) string {
	return fmt.Sprintf("%.6f", v)
}
