package main

import (
	"fmt"
	"sort"
	"strings"
	"time"
)

func reportDate(ms int64) string {
	if ms <= 0 {
		return "—"
	}
	return time.UnixMilli(ms).Local().Format("02/01/2006")
}

func reportClock(ms int64) string {
	if ms <= 0 {
		return ""
	}
	return time.UnixMilli(ms).Local().Format("15:04")
}

func routeStarted(route Route, updated int64) int64 {
	if route.Started > 0 {
		return route.Started
	}
	return updated * 1000
}

func routeDate(route Route, updated int64) string {
	return reportDate(routeStarted(route, updated))
}

func routeClock(route Route, updated int64) string {
	return reportClock(routeStarted(route, updated))
}

func paymentState(s Stop) string {
	p := strings.ToLower(strings.TrimSpace(s.Payment))
	switch p {
	case "pix":
		return "A conferir"
	case "cartão", "cartao", "crédito", "credito", "débito", "debito", "pago":
		return "Pago"
	}
	if s.Cash > 0 {
		return "Pago"
	}
	if s.PaidInPDF && p == "dinheiro" {
		return "Pago no PDF · conferir valor"
	}
	return "Pendente"
}

func paymentStateClass(s Stop) string {
	if paymentState(s) == "Pago" {
		return "paid"
	}
	return "pending"
}

func (s Stop) PaymentSummary() string {
	if paymentState(s) == "A conferir" {
		return "PIX · A conferir"
	}
	return strings.TrimSpace(s.Payment)
}

func paymentMethodLabel(s Stop) string {
	p := strings.TrimSpace(s.Payment)
	if p == "" {
		return "Não informada"
	}
	return p
}

func clientObservation(s Stop) string {
	if note := strings.TrimSpace(s.ClientNote); note != "" {
		return note
	}
	if addr := strings.TrimSpace(s.Address); addr != "" {
		return addr
	}
	return "Sem observações."
}

func deliveryLine(s Stop) string {
	when := reportClock(s.Delivered)
	switch s.Status {
	case "done":
		if when != "" {
			return "concluída às " + when
		}
		return "concluída"
	case "partial":
		if when != "" {
			return "Entrega parcial às " + when
		}
		return "Entrega parcial"
	case "pending":
		return "pendente"
	case "later":
		return "voltar depois"
	case "failed":
		return "não entregue"
	case "closed":
		return "fechado"
	default:
		return "—"
	}
}

func arrivalClock(s Stop) string {
	if s.Stopped <= 0 {
		return ""
	}
	if s.Delivered == s.Stopped {
		return ""
	}
	return reportClock(s.Stopped)
}

func attendanceTime(s Stop) int64 {
	if s.Stopped > 0 {
		return s.Stopped
	}
	return s.Delivered
}

// attendanceOrderedStops coloca as paradas na ordem em que foram atendidas
// (chegada; entregue como alternativa para dados antigos). Paradas ainda não
// visitadas ficam no fim, preservando a ordem original entre elas.
func attendanceOrderedStops(stops []Stop) []Stop {
	ordered := append([]Stop(nil), stops...)
	sort.SliceStable(ordered, func(i, j int) bool {
		a, b := attendanceTime(ordered[i]), attendanceTime(ordered[j])
		if a == 0 {
			return false
		}
		if b == 0 {
			return true
		}
		return a < b
	})
	return ordered
}

func deliveryLines(s Stop) []string {
	lines := []string{}
	note := strings.TrimSpace(s.Note)
	noteLower := strings.ToLower(note)
	if note != "" {
		lines = append(lines, note)
	}
	if s.BoxesBack > 0 && !strings.Contains(noteLower, "recolhi") {
		lines = append(lines, fmt.Sprintf("Recolhi %d %s", s.BoxesBack, plural(s.BoxesBack, "caixa", "caixas")))
	}
	if s.BoxesLeft > 0 && !strings.Contains(noteLower, "deixei") {
		lines = append(lines, fmt.Sprintf("Deixei %d %s", s.BoxesLeft, plural(s.BoxesLeft, "caixa", "caixas")))
	}
	traysInNote := strings.Contains(noteLower, "deixei") && strings.Contains(noteLower, "tela")
	if s.Tray25 > 0 && !traysInNote {
		lines = append(lines, fmt.Sprintf("Deixei %d %s de 25", s.Tray25, plural(s.Tray25, "tela", "telas")))
	}
	if s.Tray30 > 0 && !traysInNote {
		lines = append(lines, fmt.Sprintf("Deixei %d %s de 30", s.Tray30, plural(s.Tray30, "tela", "telas")))
	}
	if missing := strings.TrimSpace(s.Missing); missing != "" && !strings.Contains(noteLower, "falt") {
		lines = append(lines, "Itens faltantes: "+missing)
	}
	if returned := strings.TrimSpace(s.Returned); returned != "" {
		lines = append(lines, "Itens devolvidos: "+returned)
	}
	if s.Cash > 0 {
		lines = append(lines, "Dinheiro recebido: "+money(s.Cash))
	}
	if len(lines) == 0 {
		lines = append(lines, "Sem observações.")
	}
	return lines
}

func plural(n int64, one, many string) string {
	if n == 1 {
		return one
	}
	return many
}

func todayLabel() string {
	return time.Now().Format("02/01/2006")
}

func (s Stop) nightReport() string {
	if !s.NightPickup {
		return ""
	}
	return nightLabel(s.Night)
}
