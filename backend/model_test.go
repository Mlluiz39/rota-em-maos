package main

import (
	"strings"
	"testing"
)

const validRouteJSON = `{
  "id": 1,
  "name": "Massas • Mauá",
  "state": "active",
  "started": 1796464260000,
  "location": {"lat": -23.6, "lon": -46.4, "time": 10000},
  "stops": [
    {"name":"Padaria Central","address":"Rua A, 10","clientNote":"Confeitaria","payment":"Dinheiro","status":"done","missing":"","note":"Recolhi 2 caixas","cash":2850,"boxesLeft":4,"boxesBack":2,"tray25":1,"tray30":0,"night":1,"delivered":1796467260000,"stopped":1796466900000},
    {"name":"Mercado","address":"Rua B, 20","payment":"PIX","status":"pending","missing":"","cash":0,"boxesLeft":2,"boxesBack":0,"tray25":0,"tray30":2,"night":-1}
  ]
}`

func TestDecodeRouteValid(t *testing.T) {
	route, err := decodeRoute(strings.NewReader(validRouteJSON))
	if err != nil {
		t.Fatal(err)
	}
	if route.ID != 1 || route.Name != "Massas • Mauá" || len(route.Stops) != 2 {
		t.Fatalf("rota inesperada: %+v", route)
	}
	if route.Location == nil || route.Location.Time != 10000 {
		t.Fatalf("posição inesperada: %+v", route.Location)
	}
	if route.Started != 1796464260000 || route.Stops[0].Delivered != 1796467260000 || route.Stops[0].ClientNote != "Confeitaria" {
		t.Fatalf("campos de relatório ausentes: %+v", route)
	}
}

func TestDecodeRouteRejectsBadPayloads(t *testing.T) {
	cases := map[string]string{
		"sem paradas":     `{"id":1,"name":"Rota","state":"active","stops":null}`,
		"estado inválido": `{"id":1,"name":"Rota","state":"voando","stops":[]}`,
		"id negativo":     `{"id":-1,"name":"Rota","state":"active","stops":[]}`,
		"nome vazio":      `{"id":1,"name":"","state":"active","stops":[]}`,
		"latitude":        `{"id":1,"name":"Rota","state":"active","location":{"lat":91,"lon":0,"time":1},"stops":[]}`,
		"cash negativo":   `{"id":1,"name":"Rota","state":"active","stops":[{"name":"A","status":"done","missing":"","cash":-1,"boxesLeft":0,"boxesBack":0,"tray25":0,"tray30":0,"night":-1}]}`,
		"night inválido":  `{"id":1,"name":"Rota","state":"active","stops":[{"name":"A","status":"done","missing":"","cash":0,"boxesLeft":0,"boxesBack":0,"tray25":0,"tray30":0,"night":2}]}`,
		"status inválido": `{"id":1,"name":"Rota","state":"active","stops":[{"name":"A","status":"talvez","missing":"","cash":0,"boxesLeft":0,"boxesBack":0,"tray25":0,"tray30":0,"night":-1}]}`,
		"json extra":      `{"id":1,"name":"Rota","state":"active","stops":[]} {"x":1}`,
	}
	for name, payload := range cases {
		t.Run(name, func(t *testing.T) {
			if _, err := decodeRoute(strings.NewReader(payload)); err == nil {
				t.Fatal("payload deveria ser rejeitado")
			}
		})
	}
}

func TestDecodeRouteWithoutLocation(t *testing.T) {
	route, err := decodeRoute(strings.NewReader(`{"id":2,"name":"Rota","state":"done","stops":[]}`))
	if err != nil {
		t.Fatal(err)
	}
	if route.Location != nil {
		t.Fatalf("posição deveria ser nula: %+v", route.Location)
	}
}

func TestLabels(t *testing.T) {
	if statusLabel("partial") != "Parcial" || statusLabel("closed") != "Fechado" {
		t.Fatal("rótulos de status")
	}
	if nightLabel(-1) != "—" || nightLabel(0) != "Não" || nightLabel(1) != "Sim" {
		t.Fatal("rótulos de recolhimento")
	}
	if money(2850) != "R$ 28,50" || money(5) != "R$ 0,05" {
		t.Fatal("formatação de dinheiro")
	}
}

func TestAttendanceOrderedStops(t *testing.T) {
	stops := []Stop{
		{Name: "Tarde", Status: "done", Stopped: 3000, Delivered: 4000},
		{Name: "Cedo", Status: "done", Stopped: 1000, Delivered: 2000},
		{Name: "Sem hora", Status: "pending"},
		{Name: "Por entrega", Status: "done", Delivered: 1500},
		{Name: "Meio", Status: "partial", Stopped: 2000, Delivered: 2500},
	}
	got := attendanceOrderedStops(stops)
	want := []string{"Cedo", "Por entrega", "Meio", "Tarde", "Sem hora"}
	if len(got) != len(want) {
		t.Fatalf("ordem de atendimento: %d paradas, esperado %d", len(got), len(want))
	}
	for i, name := range want {
		if got[i].Name != name {
			t.Fatalf("ordem de atendimento: posição %d = %q, esperado %q", i, got[i].Name, name)
		}
	}
	if stops[0].Name != "Tarde" {
		t.Fatal("a ordenação alterou a fatia original")
	}
}

func TestReturnedProductsSeparateFromMissing(t *testing.T) {
	input := strings.Replace(validRouteJSON, `"missing":""`, `"missing":"","returned":"2 UN × Bolo [#8]"`, 1)
	route, err := decodeRoute(strings.NewReader(input))
	if err != nil {
		t.Fatal(err)
	}
	stop := route.Stops[0]
	if stop.Status != "done" || stop.Missing != "" || stop.Returned != "2 UN × Bolo [#8]" {
		t.Fatalf("devolução alterou a entrega: %+v", stop)
	}
	stop.Missing = "1 UN × Bolo [#8]"
	lines := strings.Join(deliveryLines(stop), "\n")
	if !strings.Contains(lines, "Itens faltantes: "+stop.Missing) || !strings.Contains(lines, "Itens devolvidos: "+stop.Returned) {
		t.Fatalf("relatório: %s", lines)
	}
}

func TestPaymentInPDF(t *testing.T) {
	for _, tc := range []struct {
		stop Stop
		want string
	}{
		{Stop{Payment: "Dinheiro"}, "Pendente"},
		{Stop{Payment: "Dinheiro", PaidInPDF: true}, "Pago no PDF · conferir valor"},
		{Stop{Payment: "Dinheiro", PaidInPDF: true, Cash: 1200}, "Pago"},
		{Stop{Payment: "PIX", PaidInPDF: true}, "A conferir"},
	} {
		if got := paymentState(tc.stop); got != tc.want {
			t.Errorf("paymentState(%+v) = %q, esperado %q", tc.stop, got, tc.want)
		}
	}
}
