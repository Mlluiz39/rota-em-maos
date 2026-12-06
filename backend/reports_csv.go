package main

import (
	"bytes"
	"encoding/csv"
	"fmt"
	"net/http"
	"strings"
	"time"
)

func (s *Server) handleReportCSV(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	if !s.managerAllowed(w, r) {
		return
	}
	q := r.URL.Query()
	data, err := s.buildReport(r.Context(), "viagens", q.Get("filtro"), "", 0)
	if err != nil {
		http.Error(w, "não foi possível montar o relatório", http.StatusInternalServerError)
		return
	}

	var buf bytes.Buffer
	buf.WriteString("\xEF\xBB\xBF") // BOM para o Excel abrir em UTF-8
	out := csv.NewWriter(&buf)
	out.Comma = ';'
	if q.Get("formato") == "resumo" || q.Get("aba") == "caixas" {
		out.Write([]string{"Viagem", "ID", "Motorista", "Atualizado", "Estado", "Paradas", "Atendidas", "Parciais", "Pendentes", "Dinheiro (R$)", "Caixas deixadas", "Caixas recolhidas", "Telas 25", "Telas 30", "Pontos GPS", "Versões", "Alterações"})
		for _, row := range data.Rows {
			out.Write([]string{
				row.Route.Name,
				fmt.Sprintf("%d", row.Route.ID),
				row.Device,
				time.Unix(row.Updated, 0).Local().Format("02/01/2006 15:04"),
				stateLabel(row.Route.State),
				fmt.Sprintf("%d", row.Total),
				fmt.Sprintf("%d", row.Done),
				fmt.Sprintf("%d", row.Partial),
				fmt.Sprintf("%d", row.Pending),
				moneyCSV(row.Cash),
				fmt.Sprintf("%d", row.BoxesLeft),
				fmt.Sprintf("%d", row.BoxesBack),
				fmt.Sprintf("%d", row.Tray25),
				fmt.Sprintf("%d", row.Tray30),
				fmt.Sprintf("%d", row.Points),
				fmt.Sprintf("%d", row.Versions),
				fmt.Sprintf("%d", row.Changes),
			})
		}
		out.Flush()
		if err := out.Error(); err != nil {
			http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
			return
		}
		writeCSV(w, buf.Bytes(), "relatorios-resumo-saintdeni-"+time.Now().Format("2006-01-02")+".csv")
		return
	}

	out.Write([]string{"Viagem", "ID", "Motorista", "Atualizado", "Cliente", "Endereço", "Situação", "Pagamento", "Dinheiro (R$)", "Caixas deixadas", "Caixas recolhidas", "Telas 25", "Telas 30", "Faltou", "Telas à noite", "Pontos GPS"})
	for _, row := range data.Rows {
		for _, stop := range row.Route.Stops {
			payment := strings.TrimSpace(stop.Payment)
			if payment == "" {
				payment = "Não informado"
			}
			out.Write([]string{
				row.Route.Name,
				fmt.Sprintf("%d", row.Route.ID),
				row.Device,
				time.Unix(row.Updated, 0).Local().Format("02/01/2006 15:04"),
				stop.Name,
				stop.Address,
				statusLabel(stop.Status),
				payment,
				moneyCSV(stop.Cash),
				fmt.Sprintf("%d", stop.BoxesLeft),
				fmt.Sprintf("%d", stop.BoxesBack),
				fmt.Sprintf("%d", stop.Tray25),
				fmt.Sprintf("%d", stop.Tray30),
				stop.Missing,
				nightLabel(stop.Night),
				fmt.Sprintf("%d", row.Points),
			})
		}
	}
	out.Flush()
	if err := out.Error(); err != nil {
		http.Error(w, "não foi possível gerar o CSV", http.StatusInternalServerError)
		return
	}
	writeCSV(w, buf.Bytes(), "relatorios-detalhado-saintdeni-"+time.Now().Format("2006-01-02")+".csv")
}

func writeCSV(w http.ResponseWriter, data []byte, name string) {
	w.Header().Set("Content-Type", "text/csv; charset=utf-8")
	w.Header().Set("Content-Disposition", `attachment; filename="`+name+`"`)
	w.Header().Set("Cache-Control", "no-store")
	w.Write(data)
}

func moneyCSV(cents int64) string {
	return fmt.Sprintf("%d,%02d", cents/100, cents%100)
}
