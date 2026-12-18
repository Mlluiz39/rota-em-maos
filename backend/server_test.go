package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"
)

func testServer(t *testing.T) (*httptest.Server, *Store) {
	t.Helper()
	dir := t.TempDir()
	keys := `{"gestor":"secret","aparelhos":{"Van 1":"key1","Van 2":"key2"}}`
	if err := os.WriteFile(filepath.Join(dir, "acesso.json"), []byte(keys), 0o600); err != nil {
		t.Fatal(err)
	}
	store, err := OpenStore(filepath.Join(dir, "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	srv := httptest.NewServer(NewServer(store, newCredentials(filepath.Join(dir, "acesso.json"))).Handler())
	t.Cleanup(func() {
		srv.Close()
		store.Close()
	})
	return srv, store
}

func do(t *testing.T, method, url, token string, body io.Reader) *http.Response {
	t.Helper()
	req, err := http.NewRequest(method, url, body)
	if err != nil {
		t.Fatal(err)
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	return resp
}

func doBasic(t *testing.T, method, url string, body io.Reader) *http.Response {
	t.Helper()
	req, err := http.NewRequest(method, url, body)
	if err != nil {
		t.Fatal(err)
	}
	req.SetBasicAuth("gestor", "secret")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	return resp
}

func TestAuthAndPanel(t *testing.T) {
	srv, _ := testServer(t)
	route := validRouteJSON

	resp := do(t, "POST", srv.URL+"/api/rota", "", strings.NewReader(route))
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("POST sem chave: %d", resp.StatusCode)
	}
	resp.Body.Close()

	resp = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(route))
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("POST com chave: %d", resp.StatusCode)
	}
	resp.Body.Close()

	resp = do(t, "POST", srv.URL+"/api/conexao", "key1", nil)
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("conexão: %d", resp.StatusCode)
	}
	resp.Body.Close()

	noRedirect := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	reqPage, _ := http.NewRequest("GET", srv.URL+"/", nil)
	pageResp, err := noRedirect.Do(reqPage)
	if err != nil {
		t.Fatal(err)
	}
	if pageResp.StatusCode != http.StatusSeeOther || !strings.Contains(pageResp.Header.Get("Location"), "/login") {
		t.Fatalf("painel sem login deveria redirecionar: %d %s", pageResp.StatusCode, pageResp.Header.Get("Location"))
	}
	pageResp.Body.Close()

	resp = doBasic(t, "GET", srv.URL+"/", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("painel: %d", resp.StatusCode)
	}
	for _, want := range []string{"Rastreamento ao vivo da frota", "Massas • Mauá", "Padaria Central", "R$ 28,50", "Mapa ao vivo"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("painel não contém %q", want)
		}
	}
	if cookie := resp.Header.Get("Set-Cookie"); !strings.Contains(cookie, sessionCookie+"=") {
		t.Fatalf("cookie de sessão ausente: %q", cookie)
	}

	resp = doBasic(t, "GET", srv.URL+"/api/posicao?motorista=Van%201&rota=1", nil)
	var live livePayload
	if err := json.NewDecoder(resp.Body).Decode(&live); err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if live.Motorista != "Van 1" || live.Rota != "Massas • Mauá" || live.Location == nil || live.Location.Time != 10000 {
		t.Fatalf("posição inesperada: %+v", live)
	}
}

func TestInvalidPayload(t *testing.T) {
	srv, _ := testServer(t)
	resp := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(`{"id":1}`))
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("payload inválido: %d", resp.StatusCode)
	}
	resp.Body.Close()
}

func readEvent(t *testing.T, r *bufio.Reader) (string, string) {
	t.Helper()
	var event string
	var data []string
	for {
		line, err := r.ReadString('\n')
		if err != nil {
			t.Fatalf("lendo SSE: %v", err)
		}
		line = strings.TrimRight(line, "\r\n")
		if line == "" {
			if event != "" || len(data) > 0 {
				return event, strings.Join(data, "\n")
			}
			continue
		}
		if strings.HasPrefix(line, "event: ") {
			event = strings.TrimPrefix(line, "event: ")
		}
		if strings.HasPrefix(line, "data: ") {
			data = append(data, strings.TrimPrefix(line, "data: "))
		}
	}
}

func TestDashboardSSEPublishesOnPost(t *testing.T) {
	srv, _ := testServer(t)
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()

	req, _ := http.NewRequestWithContext(ctx, "GET", srv.URL+"/api/events", nil)
	req.SetBasicAuth("gestor", "secret")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("SSE: %d", resp.StatusCode)
	}
	reader := bufio.NewReader(resp.Body)
	event, _ := readEvent(t, reader)
	for event == "" {
		event, _ = readEvent(t, reader)
	}
	if event != "painel" {
		t.Fatalf("primeiro evento: %q", event)
	}

	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	if post.StatusCode != http.StatusNoContent {
		t.Fatalf("POST: %d", post.StatusCode)
	}
	post.Body.Close()

	event, data := readEvent(t, reader)
	if event != "painel" {
		t.Fatalf("evento após POST: %q", event)
	}
	var revision map[string]int64
	if err := json.Unmarshal([]byte(data), &revision); err != nil {
		t.Fatalf("revisão inválida: %v (%s)", err, data)
	}
	if revision["revision"] < 1 {
		t.Fatalf("revisão não avançou: %v", revision)
	}
	resp = doBasic(t, "GET", srv.URL+"/api/painel", nil)
	var panel panelResponse
	if err := json.NewDecoder(resp.Body).Decode(&panel); err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if !strings.Contains(panel.Side, "Padaria Central") {
		t.Fatalf("painel ao vivo sem a parada: %s", panel.Side)
	}
	if !strings.Contains(panel.Stats, "R$ 28,50") {
		t.Fatalf("resumo sem o dinheiro: %s", panel.Stats)
	}
}

func TestLiveSSE(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	url := fmt.Sprintf("%s/api/events?motorista=Van%%201&rota=1", srv.URL)
	req, _ := http.NewRequestWithContext(ctx, "GET", url, nil)
	req.SetBasicAuth("gestor", "secret")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	reader := bufio.NewReader(resp.Body)
	event, data := readEvent(t, reader)
	for event == "" {
		event, data = readEvent(t, reader)
	}
	if event != "posicao" {
		t.Fatalf("evento inicial: %q", event)
	}
	var first livePayload
	if err := json.Unmarshal([]byte(data), &first); err != nil {
		t.Fatal(err)
	}
	if first.Location == nil || first.Location.Time != 10000 {
		t.Fatalf("posição inicial: %+v", first)
	}

	updated := strings.Replace(validRouteJSON, `"time": 10000`, `"time": 20000`, 1)
	updated = strings.Replace(updated, `"lat": -23.6`, `"lat": -23.7`, 1)
	post = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(updated))
	post.Body.Close()

	event, data = readEvent(t, reader)
	if event != "posicao" {
		t.Fatalf("evento após POST: %q", event)
	}
	var second livePayload
	if err := json.Unmarshal([]byte(data), &second); err != nil {
		t.Fatal(err)
	}
	if second.Location == nil || second.Location.Time != 20000 || second.Location.Lat != -23.7 {
		t.Fatalf("posição atualizada: %+v", second.Location)
	}
}

func TestReportsAndPointHistory(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	if post.StatusCode != http.StatusNoContent {
		t.Fatalf("POST: %d", post.StatusCode)
	}
	post.Body.Close()
	// Um segundo envio com posição nova grava outro ponto no histórico.
	second := strings.Replace(validRouteJSON, `"time": 10000`, `"time": 20000`, 1)
	post = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(second))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("relatórios: %d", resp.StatusCode)
	}
	for _, want := range []string{"Relatórios do motorista", "Padaria Central", "Dinheiro", "Caixas e Telas"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("relatórios sem %q", want)
		}
	}
	resp = doBasic(t, "GET", srv.URL+"/relatorios?aba=caixas", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !bytes.Contains(body, []byte("Caixas deixadas")) {
		t.Fatal("aba de caixas não renderizou")
	}
}

func TestReportsDayPDF(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()
	other := strings.Replace(validRouteJSON, `"id": 1`, `"id": 2`, 1)
	other = strings.Replace(other, `"name": "Massas • Mauá"`, `"name": "Rota outro dia"`, 1)
	other = strings.Replace(other, `"started": 1796464260000`, `"started": 1796550660000`, 1)
	post = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(other))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios?dia=2026-12-05&imprimir=1", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("relatório do dia: %d", resp.StatusCode)
	}
	for _, want := range []string{"Relatório do dia de trabalho", "05/12/2026", "Massas • Mauá", "Ver todos os dias", "replaceState", `target="_blank"`, `name="visualizar" value="1"`, "Relatório do dia", "data-day-picker", "day-picker-toggle"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("PDF do dia sem %q", want)
		}
	}
	if bytes.Contains(body, []byte("Rota outro dia")) {
		t.Fatal("PDF do dia 05/12 incluiu rota de outro dia")
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios?dia=2026-12-05&visualizar=1&filtro=outra", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	for _, want := range []string{"05/12/2026", "MASSAS • MAUÁ", "A conferir", "Imprimir dia / PDF", `onclick="window.print()"`, `<section class="day-data">`} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("visualização diária sem %q", want)
		}
	}
	if bytes.Contains(body, []byte("ROTA OUTRO DIA")) || bytes.Contains(body, []byte("replaceState")) {
		t.Fatal("visualização diária incluiu outra data ou impressão automática")
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios?dia=2026-12-06", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	for _, want := range []string{"Relatório do dia de trabalho", "06/12/2026", "Rota outro dia"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("relatório do dia 06/12 sem %q", want)
		}
	}
	if bytes.Contains(body, []byte("Massas • Mauá")) {
		t.Fatal("relatório do dia 06/12 incluiu rota de outro dia")
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios.csv?dia=2026-12-06", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("Rota outro dia")) {
		t.Fatalf("CSV do dia 06/12: %d", resp.StatusCode)
	}
	if bytes.Contains(body, []byte("Massas • Mauá")) {
		t.Fatal("CSV do dia 06/12 incluiu rota de outro dia")
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios?dia=invalido", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !bytes.Contains(body, []byte("Massas • Mauá")) || !bytes.Contains(body, []byte("Rota outro dia")) {
		t.Fatal("data inválida deveria mostrar todos os relatórios")
	}

	resp = doBasic(t, "GET", srv.URL+"/static/app.js", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("day-picker-toggle")) {
		t.Fatal("app.js sem o seletor de dia customizado")
	}
	resp = doBasic(t, "GET", srv.URL+"/static/app.css", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("day-picker-popover")) {
		t.Fatal("app.css sem os estilos do seletor de dia")
	}
}

func TestReportsCSV(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios.csv", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("CSV: %d", resp.StatusCode)
	}
	if !strings.Contains(resp.Header.Get("Content-Type"), "text/csv") {
		t.Fatalf("content-type: %s", resp.Header.Get("Content-Type"))
	}
	if !strings.Contains(resp.Header.Get("Content-Disposition"), ".csv") {
		t.Fatalf("disposition: %s", resp.Header.Get("Content-Disposition"))
	}
	for _, want := range []string{"Data;Rota;Saída", "Padaria Central", "Confeitaria", "Pago;Dinheiro", "A conferir;PIX", "concluída às 07:41", "Dinheiro", "R$"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("CSV sem %q", want)
		}
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios.csv?formato=resumo", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !bytes.Contains(body, []byte("Parciais;Pendentes")) || !bytes.Contains(body, []byte("Massas • Mauá")) {
		t.Fatalf("resumo CSV inesperado: %s", body)
	}
}

func TestReportsPrintAttendanceOrder(t *testing.T) {
	srv, _ := testServer(t)
	routeOne := `{"id":7,"name":"Ordem de atendimento","state":"done","started":1796464260000,"stops":[{"name":"Cliente Tarde","status":"done","stopped":1796467000000,"delivered":1796467100000},{"name":"Cliente Cedo","status":"done","stopped":1796465000000,"delivered":1796466000000},{"name":"Cliente Pendente","status":"pending"}]}`
	routeTwo := `{"id":8,"name":"Rota Segunda","state":"done","started":1796470000000,"stops":[{"name":"Cliente Segunda","status":"done","stopped":1796470100000,"delivered":1796470200000}]}`
	for _, payload := range []string{routeOne, routeTwo} {
		resp := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(payload))
		if resp.StatusCode != http.StatusNoContent {
			t.Fatalf("POST: %d", resp.StatusCode)
		}
		resp.Body.Close()
	}
	resp := doBasic(t, "GET", srv.URL+"/relatorios", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	start := bytes.Index(body, []byte(`<section class="print-report"`))
	if start < 0 {
		t.Fatal("seção de impressão ausente")
	}
	printed := body[start:]
	pos := func(text string) int {
		index := bytes.Index(printed, []byte(text))
		if index < 0 {
			t.Fatalf("PDF sem %q", text)
		}
		return index
	}
	if pos("Cliente Cedo") >= pos("Cliente Tarde") {
		t.Fatal("PDF não seguiu a ordem de chegada dos clientes")
	}
	if pos("Cliente Tarde") >= pos("Cliente Pendente") {
		t.Fatal("cliente pendente deveria ficar depois dos atendidos")
	}
	if pos("ORDEM DE ATENDIMENTO") >= pos("ROTA SEGUNDA") {
		t.Fatal("PDF não seguiu a ordem cronológica das rotas")
	}
}

func TestAuditExports(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()

	changed := strings.Replace(validRouteJSON, `"status":"done"`, `"status":"partial"`, 1)
	changed = strings.Replace(changed, `"cash":2850`, `"cash":3000`, 1)
	changed = strings.Replace(changed, `"payment":"Dinheiro"`, `"payment":"PIX"`, 1)
	changed = strings.Replace(changed, `"time": 10000`, `"time": 20000`, 1)
	post = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(changed))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios/pontos.csv?motorista=Van%201&rota=1", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !strings.Contains(resp.Header.Get("Content-Type"), "text/csv") {
		t.Fatalf("pontos CSV: %d %s", resp.StatusCode, resp.Header.Get("Content-Type"))
	}
	if !bytes.Contains(body, []byte("Latitude;Longitude")) || bytes.Count(body, []byte("\n")) < 3 {
		t.Fatalf("pontos CSV inesperado: %s", body)
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios/historico.csv?motorista=Van%201&rota=1", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("histórico CSV: %d", resp.StatusCode)
	}
	for _, want := range []string{"Campo;Antes;Depois", "Situação;Entregue;Parcial", "Pagamento;Dinheiro;PIX"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("histórico CSV sem %q: %s", want, body)
		}
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !bytes.Contains(body, []byte("Histórico de alterações")) {
		t.Fatal("a tela de relatórios não exibiu o histórico")
	}
}

func TestPairPageAndRotate(t *testing.T) {
	srv, _ := testServer(t)
	resp := doBasic(t, "GET", srv.URL+"/parear", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("parear: %d", resp.StatusCode)
	}
	if !bytes.Contains(body, []byte("Parear aparelho")) || !bytes.Contains(body, []byte("Código deste aparelho")) {
		t.Fatal("página de pareamento incompleta")
	}
	code := regexp.MustCompile(`\b\d{6}\b`).Find(body)
	if code == nil {
		t.Fatal("nenhum código de 6 dígitos na página")
	}

	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	req, _ := http.NewRequest("POST", srv.URL+"/parear", strings.NewReader("acao=rotate&nome=Van+1"))
	req.SetBasicAuth("gestor", "secret")
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("rotação: %d", resp.StatusCode)
	}

	resp = doBasic(t, "GET", srv.URL+"/parear", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if bytes.Equal(code, regexp.MustCompile(`\b\d{6}\b`).Find(body)) {
		t.Fatal("código não mudou após rotação")
	}
}

func TestBadDeviceCodesAreRateLimited(t *testing.T) {
	srv, _ := testServer(t)
	for i := 0; i < 12; i++ {
		resp := do(t, "POST", srv.URL+"/api/conexao", "codigo-errado", nil)
		if resp.StatusCode != http.StatusUnauthorized {
			t.Fatalf("tentativa %d: %d", i+1, resp.StatusCode)
		}
		resp.Body.Close()
	}
	resp := do(t, "POST", srv.URL+"/api/conexao", "codigo-errado", nil)
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("esperava 429 após 12 falhas, veio %d", resp.StatusCode)
	}
	if resp.Header.Get("Retry-After") == "" {
		t.Fatal("Retry-After ausente")
	}
}

func TestPairAddAndRemoveDevice(t *testing.T) {
	srv, _ := testServer(t)
	add := func(name string) *http.Response {
		req, _ := http.NewRequest("POST", srv.URL+"/parear", strings.NewReader("acao=add&nome="+url.QueryEscape(name)))
		req.SetBasicAuth("gestor", "secret")
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
		resp, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		return resp
	}
	resp := add("Motorista Novo")
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("cadastro: %d", resp.StatusCode)
	}
	page := doBasic(t, "GET", srv.URL+"/parear", nil)
	body, _ := io.ReadAll(page.Body)
	page.Body.Close()
	if !bytes.Contains(body, []byte("Motorista Novo")) {
		t.Fatal("motorista novo não apareceu")
	}

	req, _ := http.NewRequest("POST", srv.URL+"/parear", strings.NewReader("acao=remove&nome=Motorista+Novo"))
	req.SetBasicAuth("gestor", "secret")
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("remoção: %d", resp.StatusCode)
	}
	page = doBasic(t, "GET", srv.URL+"/parear", nil)
	body, _ = io.ReadAll(page.Body)
	page.Body.Close()
	if bytes.Contains(body, []byte("Motorista Novo")) {
		t.Fatal("motorista removido ainda aparece")
	}
}

func TestLoginFormCreatesSession(t *testing.T) {
	srv, _ := testServer(t)
	resp := do(t, "GET", srv.URL+"/login", "", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("Painel do gestor")) {
		t.Fatalf("login: %d", resp.StatusCode)
	}

	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	req, _ := http.NewRequest("POST", srv.URL+"/login", strings.NewReader("senha=secret&next=%2Frelatorios"))
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther || resp.Header.Get("Location") != "/relatorios" {
		t.Fatalf("login POST: %d %s", resp.StatusCode, resp.Header.Get("Location"))
	}
	cookies := resp.Cookies()
	if len(cookies) == 0 {
		t.Fatal("cookie de sessão ausente")
	}
	req, _ = http.NewRequest("GET", srv.URL+"/relatorios", nil)
	req.AddCookie(cookies[0])
	resp, err = client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("relatórios com sessão: %d", resp.StatusCode)
	}
}

func TestCSPAllowsSameOriginForms(t *testing.T) {
	srv, _ := testServer(t)
	resp := do(t, "GET", srv.URL+"/login", "", nil)
	defer resp.Body.Close()
	csp := resp.Header.Get("Content-Security-Policy")
	if !strings.Contains(csp, "form-action 'self'") || strings.Contains(csp, "form-action 'none'") {
		t.Fatalf("CSP bloqueia formulários: %s", csp)
	}
}

func TestLoginOriginBehindProxy(t *testing.T) {
	srv, _ := testServer(t)
	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}

	post := func(origin, fetchSite, forwardedHost string) int {
		req, _ := http.NewRequest("POST", srv.URL+"/login", strings.NewReader("senha=secret"))
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		if origin != "" {
			req.Header.Set("Origin", origin)
		}
		if fetchSite != "" {
			req.Header.Set("Sec-Fetch-Site", fetchSite)
		}
		if forwardedHost != "" {
			req.Header.Set("X-Forwarded-Host", forwardedHost)
		}
		resp, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		resp.Body.Close()
		return resp.StatusCode
	}

	if got := post("http://localhost:9999", "same-origin", ""); got != http.StatusSeeOther {
		t.Fatalf("same-origin com Origin divergente: %d", got)
	}
	if got := post("https://painel.exemplo.com", "same-origin", "painel.exemplo.com"); got != http.StatusSeeOther {
		t.Fatalf("proxy com X-Forwarded-Host: %d", got)
	}
	if got := post("https://outro.site", "cross-site", ""); got != http.StatusForbidden {
		t.Fatalf("cross-site deveria ser recusado: %d", got)
	}
}

func TestPurgeHistoricalDevice(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "acesso.json"), []byte(`{"gestor":"secret","aparelhos":{"Van 1":"key1"}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	store, err := OpenStore(filepath.Join(dir, "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	server := NewServer(store, newCredentials(filepath.Join(dir, "acesso.json")))
	srv := httptest.NewServer(server.Handler())
	defer srv.Close()

	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()
	if err := server.creds.removeDevice("Van 1"); err != nil {
		t.Fatal(err)
	}

	page := doBasic(t, "GET", srv.URL+"/parear", nil)
	body, _ := io.ReadAll(page.Body)
	page.Body.Close()
	if !bytes.Contains(body, []byte("Remover histórico")) {
		t.Fatal("histórico órfão não apareceu")
	}

	req, _ := http.NewRequest("POST", srv.URL+"/parear", strings.NewReader("acao=purge&nome=Van+1"))
	req.SetBasicAuth("gestor", "secret")
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("purge: %d", resp.StatusCode)
	}
	rows, err := store.List(context.Background())
	if err != nil || len(rows) != 0 {
		t.Fatalf("histórico não removido: %v %v", rows, err)
	}
}

func TestPanelMarksStaleRouteOffline(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "acesso.json"), []byte(`{"gestor":"secret","aparelhos":{"Van 1":"key1"}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	store, err := OpenStore(filepath.Join(dir, "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	if err := store.Save(context.Background(), "Van 1", sampleRoute(1, 100)); err != nil {
		t.Fatal(err)
	}
	server := NewServer(store, newCredentials(filepath.Join(dir, "acesso.json")))
	panel, err := server.buildPanel(context.Background(), "", 0)
	if err != nil {
		t.Fatal(err)
	}
	if panel.ActiveDrivers != 1 {
		t.Fatalf("rota recente deveria estar online: %d", panel.ActiveDrivers)
	}
	if _, err := store.db.Exec(`UPDATE routes SET updated=? WHERE device='Van 1'`, time.Now().Add(-10*time.Minute).Unix()); err != nil {
		t.Fatal(err)
	}
	panel, err = server.buildPanel(context.Background(), "", 0)
	if err != nil {
		t.Fatal(err)
	}
	if panel.ActiveDrivers != 0 {
		t.Fatalf("rota antiga não deveria estar online: %d", panel.ActiveDrivers)
	}
}

func TestReportPrintLayout(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()
	resp := doBasic(t, "GET", srv.URL+"/relatorios", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("relatórios: %d", resp.StatusCode)
	}
	for _, want := range []string{"print-report", "SAINTDENI ROTAS", "Confeitaria", "concluída às 07:41", "Obs. do cliente", "Recolhi 2 caixas", "Limpar relatórios", "Editar", "Apagar viagem", "Ficha / PDF"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("impressão sem %q", want)
		}
	}
}

func TestReportEditDeleteAndClear(t *testing.T) {
	srv, store := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios/editar?motorista=Van%201&rota=1", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("Salvar alterações")) || !bytes.Contains(body, []byte("stop_0_name")) {
		t.Fatalf("edição: %d", resp.StatusCode)
	}

	form := url.Values{}
	form.Set("name", "Rota editada")
	form.Set("stop_0_returned", "1 bolo")
	form.Set("state", "active")
	form.Set("started", "2026-12-05T06:51")
	form.Set("ended", "")
	for i, stop := range []map[string]string{
		{"name": "Padaria Editada", "address": "Rua A, 10", "client_note": "Confeitaria", "payment": "Dinheiro", "status": "done", "cash": "30,00", "boxes_left": "4", "boxes_back": "2", "tray25": "1", "tray30": "0", "night": "1", "delivered": "2026-12-05T07:41", "stopped": "2026-12-05T07:35", "missing": "", "note": "Recolhi 2 caixas"},
		{"name": "Mercado", "address": "Rua B, 20", "client_note": "", "payment": "PIX", "status": "pending", "cash": "0", "boxes_left": "2", "boxes_back": "0", "tray25": "0", "tray30": "2", "night": "-1", "delivered": "", "stopped": "", "missing": "", "note": ""},
	} {
		for key, value := range stop {
			form.Set(fmt.Sprintf("stop_%d_%s", i, key), value)
		}
	}
	req, _ := http.NewRequest("POST", srv.URL+"/relatorios/editar?motorista=Van%201&rota=1", strings.NewReader(form.Encode()))
	req.SetBasicAuth("gestor", "secret")
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	client := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("salvar edição: %d", resp.StatusCode)
	}
	rows, err := store.List(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(rows) != 1 || rows[0].Route.Name != "Rota editada" || rows[0].Route.Stops[0].Cash != 3000 || rows[0].Route.Stops[0].Returned != "1 bolo" {
		t.Fatalf("edição não aplicada: %+v", rows)
	}

	req, _ = http.NewRequest("POST", srv.URL+"/relatorios/apagar?motorista=Van%201&rota=1", nil)
	req.SetBasicAuth("gestor", "secret")
	resp, err = client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("apagar: %d", resp.StatusCode)
	}
	rows, err = store.List(context.Background())
	if err != nil || len(rows) != 0 {
		t.Fatalf("viagem não apagada: %v %v", rows, err)
	}

	post = do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()
	req, _ = http.NewRequest("POST", srv.URL+"/relatorios/limpar", nil)
	req.SetBasicAuth("gestor", "secret")
	resp, err = client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusSeeOther {
		t.Fatalf("limpar: %d", resp.StatusCode)
	}
	if rows, err = store.List(context.Background()); err != nil || len(rows) != 0 {
		t.Fatalf("relatórios não limpos: %v %v", rows, err)
	}
}

func TestCustomConfirmModalReplacesBrowserConfirm(t *testing.T) {
	srv, _ := testServer(t)
	resp := do(t, "GET", srv.URL+"/static/app.js", "", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte("confirm-overlay")) {
		t.Fatalf("app.js: %d", resp.StatusCode)
	}
	for _, path := range []string{"/parear", "/relatorios"} {
		resp = doBasic(t, "GET", srv.URL+path, nil)
		page, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		if bytes.Contains(page, []byte("onsubmit=\"return confirm(")) {
			t.Fatalf("%s ainda usa confirm nativo", path)
		}
		if !bytes.Contains(page, []byte("/static/app.js")) {
			t.Fatalf("%s não carrega o modal", path)
		}
	}
}

func TestClientReportCSVAndPDF(t *testing.T) {
	srv, _ := testServer(t)
	post := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	post.Body.Close()

	resp := doBasic(t, "GET", srv.URL+"/relatorios/cliente?nome=Padaria+Central", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("cliente: %d", resp.StatusCode)
	}
	for _, want := range []string{"Padaria Central", "Baixar CSV", "Imprimir / PDF", "Histórico do cliente"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("cliente sem %q", want)
		}
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios/cliente.csv?nome=Padaria+Central", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !strings.Contains(resp.Header.Get("Content-Type"), "text/csv") {
		t.Fatalf("CSV cliente: %d", resp.StatusCode)
	}
	for _, want := range []string{"Data;Rota;Motorista", "Padaria Central", "Confeitaria", "Pago;Dinheiro"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("CSV cliente sem %q: %s", want, body)
		}
	}

	resp = doBasic(t, "GET", srv.URL+"/relatorios", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !bytes.Contains(body, []byte("/relatorios/cliente?")) {
		t.Fatal("relatório não linka o cliente")
	}
}

func TestProductCatalog(t *testing.T) {
	srv, _ := testServer(t)
	url := srv.URL + "/api/produtos"
	refused := do(t, "GET", url, "", nil)
	refused.Body.Close()
	if refused.StatusCode != 401 {
		t.Fatalf("sem chave: %d", refused.StatusCode)
	}
	result := do(t, "GET", url, "key1", nil)
	defer result.Body.Close()
	var products []catalogProduct
	if err := json.NewDecoder(result.Body).Decode(&products); err != nil {
		t.Fatal(err)
	}
	if result.StatusCode != 200 || len(products) != 230 {
		t.Fatalf("status %d, produtos %d", result.StatusCode, len(products))
	}
}

func TestDirectoryPanelAndDevice(t *testing.T) {
	srv, _ := testServer(t)
	client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	form := url.Values{"action": {"create"}, "name": {"Padaria A"}, "address": {"Rua A, 10"}}
	submit := func(want int, site string) {
		req, _ := http.NewRequest("POST", srv.URL+"/clientes", strings.NewReader(form.Encode()))
		req.SetBasicAuth("gestor", "secret")
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		req.Header.Set("Sec-Fetch-Site", site)
		resp, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != want {
			t.Fatalf("POST %v: %d", form.Get("action"), resp.StatusCode)
		}
	}
	fetch := func() []directoryClient {
		resp := do(t, "GET", srv.URL+"/api/clientes", "key1", nil)
		defer resp.Body.Close()
		var list []directoryClient
		if err := json.NewDecoder(resp.Body).Decode(&list); err != nil {
			t.Fatal(err)
		}
		return list
	}
	refused := do(t, "GET", srv.URL+"/api/clientes", "", nil)
	refused.Body.Close()
	if refused.StatusCode != 401 {
		t.Fatal(refused.StatusCode)
	}
	submit(403, "cross-site")
	submit(303, "same-origin")
	list := fetch()
	if len(list) != 1 || list[0].Address != "Rua A, 10" {
		t.Fatal(list)
	}
	page := doBasic(t, "GET", srv.URL+"/clientes", nil)
	body, _ := io.ReadAll(page.Body)
	page.Body.Close()
	if !bytes.Contains(body, []byte("Rua A, 10")) || !bytes.Contains(body, []byte("</html>")) {
		t.Fatal(string(body))
	}
	form.Set("id", list[0].ID)
	form.Set("revision", "1")
	form.Set("action", "edit")
	form.Set("address", "Rua B, 20")
	form.Set("night_pickup", "1")
	form.Set("lat", "-23,55")
	form.Set("lon", "-46.63")
	submit(303, "same-origin")
	list = fetch()
	if list[0].Address != "Rua B, 20" || list[0].Lat != -23.55 || !list[0].NightPickup {
		t.Fatal(list)
	}
	form.Set("action", "delete")
	submit(409, "same-origin")
	form.Set("revision", "2")
	submit(303, "same-origin")
	if len(fetch()) != 0 {
		t.Fatal("Cliente excluído ainda visível")
	}
}

func TestManageCatalogAndDeviceList(t *testing.T) {
	srv, store := testServer(t)
	client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	form := url.Values{"action": {"create"}, "code": {"98001"}, "name": {"Pão integral"}, "unit": {"UN"}}
	post := func(site string, manager bool, want int) {
		req, _ := http.NewRequest("POST", srv.URL+"/produtos", strings.NewReader(form.Encode()))
		if manager {
			req.SetBasicAuth("gestor", "secret")
		} else {
			req.Header.Set("Authorization", "Bearer key1")
		}
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		req.Header.Set("Sec-Fetch-Site", site)
		resp, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != want {
			t.Fatalf("POST %s: %d, esperado %d", form.Get("action"), resp.StatusCode, want)
		}
	}
	check := func(code int, name, unit string) {
		resp := do(t, "GET", srv.URL+"/api/produtos", "key1", nil)
		defer resp.Body.Close()
		var list []catalogProduct
		if err := json.NewDecoder(resp.Body).Decode(&list); err != nil {
			t.Fatal(err)
		}
		for _, p := range list {
			if p.Code == code {
				if p.Name != name || p.Unit != unit {
					t.Fatal(p)
				}
				return
			}
		}
		if name != "" {
			t.Fatal("Produto ausente", code)
		}
	}
	post("same-origin", false, 303)
	post("cross-site", true, 403)
	check(98001, "", "")
	post("same-origin", true, 303)
	post("same-origin", true, 409)
	check(98001, "Pão integral", "UN")
	page := doBasic(t, "GET", srv.URL+"/produtos", nil)
	body, _ := io.ReadAll(page.Body)
	page.Body.Close()
	if !bytes.Contains(body, []byte("Pão integral")) || !bytes.Contains(body, []byte("</html>")) {
		t.Fatal("Falha ao renderizar produtos")
	}
	form.Set("action", "edit")
	form.Set("old_name", "Pão integral")
	form.Set("old_unit", "UN")
	form.Set("name", "Pão de leite")
	form.Set("unit", "KG")
	post("same-origin", true, 303)
	check(98001, "Pão de leite", "KG")
	form.Set("action", "delete")
	post("same-origin", true, 409)
	form.Set("old_name", "Pão de leite")
	form.Set("old_unit", "KG")
	post("same-origin", true, 303)
	check(98001, "", "")
	// Um produto da lista inicial excluído pelo gestor permanece excluído após reiniciar.
	list, err := store.listProducts(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	seed := list[0]
	form.Set("code", fmt.Sprint(seed.Code))
	form.Set("old_name", seed.Name)
	form.Set("old_unit", seed.Unit)
	post("same-origin", true, 303)
	if err := store.initCatalog(); err != nil {
		t.Fatal(err)
	}
	check(seed.Code, "", "")
}

func TestMotoristaPWAAndContext(t *testing.T) {
	srv, _ := testServer(t)
	for _, path := range []string{"/motorista/", "/motorista/app.js", "/motorista/app.css", "/motorista/manifest.webmanifest", "/motorista/sw.js", "/motorista/icon-192.png"} {
		resp := do(t, "GET", srv.URL+path, "", nil)
		body, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK || len(body) == 0 {
			t.Fatalf("%s: %d", path, resp.StatusCode)
		}
	}
	resp := do(t, "GET", srv.URL+"/motorista/", "", nil)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	for _, want := range []string{"manifest.webmanifest", "app.js", "Código do aparelho"} {
		if !bytes.Contains(body, []byte(want)) {
			t.Fatalf("PWA sem %q", want)
		}
	}
	resp = do(t, "GET", srv.URL+"/api/motorista/context", "key1", nil)
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte(`"device":"Van 1"`)) {
		t.Fatalf("contexto PWA: %d %s", resp.StatusCode, body)
	}
	resp = do(t, "GET", srv.URL+"/api/motorista/context", "", nil)
	resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("contexto sem token: %d", resp.StatusCode)
	}
}

func TestPWAAppAliasAndVersioning(t *testing.T) {
	srv, _ := testServer(t)
	assets := []string{"", "index.html", "app.js", "app.css", "sw.js", "manifest.webmanifest", "icon-192.png", "icon-512.png", "icon-maskable.png", "apple-touch-icon.png"}
	bodies := map[string][]byte{}
	for _, base := range []string{"/motorista/", "/app/"} {
		for _, asset := range assets {
			resp := do(t, "GET", srv.URL+base+asset, "", nil)
			body, _ := io.ReadAll(resp.Body)
			resp.Body.Close()
			if resp.StatusCode != http.StatusOK || len(body) == 0 {
				t.Fatalf("%s%s: %d", base, asset, resp.StatusCode)
			}
			for _, placeholder := range []string{"__PWA_VERSION__", "__PWA_CACHE_PREFIX__", "<!--PWA_LEGACY_NOTICE-->"} {
				if bytes.Contains(body, []byte(placeholder)) {
					t.Fatalf("%s%s ainda contém %q", base, asset, placeholder)
				}
			}
			switch asset {
			case "", "index.html":
				bodies[base+"index"] = body
			case "app.js":
				bodies[base+"app.js"] = body
			case "sw.js":
				bodies[base+"sw"] = body
			case "manifest.webmanifest":
				bodies[base+"manifest"] = body
				if ct := resp.Header.Get("Content-Type"); !strings.HasPrefix(ct, "application/manifest+json") {
					t.Fatalf("%s%s Content-Type: %q", base, asset, ct)
				}
			}
		}
	}
	for _, base := range []string{"/motorista/", "/app/"} {
		index := bodies[base+"index"]
		if bytes.Contains(index, []byte(`"/motorista/`)) {
			t.Fatalf("índice de %s ainda aponta para /motorista/", base)
		}
		if !bytes.Contains(index, []byte(`href="manifest.webmanifest"`)) {
			t.Fatalf("índice de %s sem link relativo do manifest", base)
		}
		if !bytes.Contains(index, []byte(`src="app.js?v=`+pwaVersion+`"`)) {
			t.Fatalf("índice de %s sem versão centralizada", base)
		}
		appJS := bodies[base+"app.js"]
		if bytes.Contains(appJS, []byte(`/motorista/sw.js`)) || !bytes.Contains(appJS, []byte(`register("sw.js?v=`+pwaVersion+`"`)) {
			t.Fatalf("app.js de %s não registra o SW no próprio escopo", base)
		}
		manifest := bodies[base+"manifest"]
		for _, want := range []string{`"id": "./"`, `"start_url": "./"`, `"scope": "./"`, "icon-maskable.png?v=" + pwaVersion, "icon-192.png?v=" + pwaVersion, "icon-512.png?v=" + pwaVersion} {
			if !bytes.Contains(manifest, []byte(want)) {
				t.Fatalf("manifest de %s sem %s", base, want)
			}
		}
		if !bytes.Contains(bodies[base+"sw"], []byte(pwaVersion)) {
			t.Fatalf("service worker de %s sem a versão centralizada", base)
		}
	}
	if !bytes.Contains(bodies["/motorista/index"], []byte("legacy-notice")) {
		t.Fatal("escopo antigo deveria exibir o aviso de migração")
	}
	if bytes.Contains(bodies["/app/index"], []byte("legacy-notice")) {
		t.Fatal("escopo novo não deveria exibir o aviso de migração")
	}
	motoristaSW := string(bodies["/motorista/sw"])
	appSW := string(bodies["/app/sw"])
	if !strings.Contains(motoristaSW, `CACHE_PREFIX = "`+pwaCachePrefixMotorista+`"`) || strings.Contains(motoristaSW, pwaCachePrefixApp) {
		t.Fatal("service worker do escopo antigo está com o prefixo de cache errado")
	}
	if !strings.Contains(appSW, `CACHE_PREFIX = "`+pwaCachePrefixApp+`"`) {
		t.Fatal("service worker do escopo novo está com o prefixo de cache errado")
	}

	noRedirect := &http.Client{CheckRedirect: func(req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	for _, tc := range []struct{ path, want string }{{"/motorista", "/motorista/"}, {"/app", "/app/"}} {
		resp, err := noRedirect.Get(srv.URL + tc.path)
		if err != nil {
			t.Fatal(err)
		}
		resp.Body.Close()
		if resp.StatusCode != http.StatusMovedPermanently || resp.Header.Get("Location") != tc.want {
			t.Fatalf("%s deveria redirecionar para %s: %d %s", tc.path, tc.want, resp.StatusCode, resp.Header.Get("Location"))
		}
	}
}

func TestRouteTemplatesAPI(t *testing.T) {
	srv, _ := testServer(t)
	ctx := do(t, "GET", srv.URL+"/api/motorista/context", "key1", nil)
	body, _ := io.ReadAll(ctx.Body)
	ctx.Body.Close()
	if !bytes.Contains(body, []byte(`"templates":[]`)) {
		t.Fatalf("contexto sem templates: %s", body)
	}
	payload := `{"name":"Rota teste","items":[{"name":"Padaria Central","address":"Rua A, 10","caixa":4,"tela25":2,"tela30":0}]}`
	post := do(t, "POST", srv.URL+"/api/motorista/rotas", "key1", strings.NewReader(payload))
	if post.StatusCode != http.StatusOK {
		t.Fatalf("salvar template: %d", post.StatusCode)
	}
	post.Body.Close()
	list := do(t, "GET", srv.URL+"/api/motorista/rotas", "key1", nil)
	body, _ = io.ReadAll(list.Body)
	list.Body.Close()
	if !bytes.Contains(body, []byte(`"name":"Rota teste"`)) || !bytes.Contains(body, []byte(`"caixa":4`)) {
		t.Fatalf("template não retornado: %s", body)
	}
	var templates []map[string]any
	if err := json.Unmarshal(body, &templates); err != nil || len(templates) != 1 {
		t.Fatalf("templates inválidos: %v %v", templates, err)
	}
	req, _ := http.NewRequest("DELETE", srv.URL+"/api/motorista/rotas?id="+fmt.Sprint(templates[0]["id"]), nil)
	req.Header.Set("Authorization", "Bearer key1")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("apagar template: %d", resp.StatusCode)
	}
}

func TestDriverClientsAPI(t *testing.T) {
	srv, _ := testServer(t)
	create := `{"action":"create","name":"Padaria Central","address":"Rua A, 10","lat":-23.6,"lon":-46.4}`
	resp := do(t, "POST", srv.URL+"/api/motorista/clientes", "key1", strings.NewReader(create))
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusCreated || !bytes.Contains(body, []byte(`"name":"Padaria Central"`)) {
		t.Fatalf("criar cliente: %d %s", resp.StatusCode, body)
	}
	var client directoryClient
	if err := json.Unmarshal(body, &client); err != nil || client.ID == "" || client.Revision != 1 {
		t.Fatalf("cliente retornado: %+v %v", client, err)
	}
	edit := `{"action":"edit","id":"` + client.ID + `","revision":1,"name":"Padaria Central 2","address":"Rua B, 20","lat":-23.7,"lon":-46.5}`
	resp = do(t, "POST", srv.URL+"/api/motorista/clientes", "key1", strings.NewReader(edit))
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Contains(body, []byte(`"revision":2`)) {
		t.Fatalf("editar cliente: %d %s", resp.StatusCode, body)
	}
	deleteBody := `{"action":"delete","id":"` + client.ID + `","revision":2}`
	resp = do(t, "POST", srv.URL+"/api/motorista/clientes", "key1", strings.NewReader(deleteBody))
	resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("excluir cliente: %d", resp.StatusCode)
	}
}

func TestHistoryAPI(t *testing.T) {
	srv, _ := testServer(t)
	resp := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("salvar rota: %d", resp.StatusCode)
	}
	list := do(t, "GET", srv.URL+"/api/motorista/historico", "key1", nil)
	body, _ := io.ReadAll(list.Body)
	list.Body.Close()
	if list.StatusCode != http.StatusOK || !bytes.Contains(body, []byte(`"stops":2`)) {
		t.Fatalf("histórico: %d %s", list.StatusCode, body)
	}
	var summaries []routeSummary
	if err := json.Unmarshal(body, &summaries); err != nil || len(summaries) == 0 {
		t.Fatalf("resumos: %v %v", summaries, err)
	}
	detail := do(t, "GET", srv.URL+"/api/motorista/historico?id="+fmt.Sprint(summaries[0].ID), "key1", nil)
	body, _ = io.ReadAll(detail.Body)
	detail.Body.Close()
	if detail.StatusCode != http.StatusOK || !bytes.Contains(body, []byte(`"name":"Massas • Mauá"`)) {
		t.Fatalf("detalhe: %d %s", detail.StatusCode, body)
	}
}

func TestDeliveryDiscrepancies(t *testing.T) {
	if got := stampFull(1796464260000); !strings.HasPrefix(got, "05/12/2026 ") {
		t.Fatalf("horário da parada: %s", got)
	}
	got := deliveryDiscrepancies([]Stop{
		{Name: "PIX", Status: "done", Payment: "PIX"},
		{Name: "Dinheiro", Status: "done", Cash: 100},
		{Status: "pending"}, {Status: "later"},
		{Name: "A", Status: "closed", Stopped: 10},
		{Name: "B", Status: "done", Delivered: 20},
		{Name: "C", Status: "partial", Missing: "2 caixas", Stopped: 30},
		{Name: "D", Status: "failed"},
		{Name: "E", Status: "partial", Payment: "PIX"},
	})
	want := []deliveryDiscrepancy{
		{"C", "Entrega parcial · Faltou: 2 caixas · Pagamento pendente", 30},
		{"B", "Pagamento pendente", 20},
		{"A", "Fechado", 10},
		{"D", "Não entregue", 0},
		{"E", "Entrega parcial", 0},
	}
	if len(got) != len(want) {
		t.Fatalf("divergências: %+v", got)
	}
	for i := range want {
		if got[i] != want[i] {
			t.Errorf("obtido %+v, esperado %+v", got[i], want[i])
		}
	}
}

func TestNightPickupReport(t *testing.T) {
	srv, store := testServer(t)
	resp := do(t, "POST", srv.URL+"/api/rota", "key1", strings.NewReader(validRouteJSON))
	resp.Body.Close()
	check := func(want int) {
		t.Helper()
		page := doBasic(t, "GET", srv.URL+"/relatorios?dia=2026-12-05&visualizar=1", nil)
		defer page.Body.Close()
		body, _ := io.ReadAll(page.Body)
		if !bytes.Contains(body, []byte("Padaria Central")) || bytes.Count(body, []byte("Recolheu telas da noite?")) != want || (want == 1 && !bytes.Contains(body, []byte("Recolheu telas da noite? Sim"))) {
			t.Fatalf("retiradas esperadas: %d", want)
		}
	}
	check(0)
	if _, err := store.db.Exec("INSERT INTO directory_clients(name,address,lat,lon,night_pickup) VALUES('Padaria Central','Outro endereço',0,0,1)"); err != nil {
		t.Fatal(err)
	}
	check(0)
	if _, err := store.db.Exec("UPDATE directory_clients SET address='Rua A, 10'"); err != nil {
		t.Fatal(err)
	}
	check(1)
}

func TestClientHistoryAcrossDevicesAndAddresses(t *testing.T) {
	srv, store := testServer(t)
	const name = "Mercado São José & Filhos"
	first := Stop{Name: name, Address: "Rua A, 1", Client: 7, Status: "done", BoxesLeft: 3, Cash: 1200, Payment: "Dinheiro", Returned: "1 bolo"}
	second := Stop{Name: name, Address: "Rua A, 1", Status: "partial", BoxesLeft: 2, Missing: "2 pães", LoadedCaixa: 4}
	other := Stop{Name: name, Address: "Rua B, 2", Status: "done", Note: "Outra filial"}
	unrelated := Stop{Name: "Outro cliente", Client: 7, Address: "Rua A, 1", Status: "done", Note: "Não incluir"}
	for i, stop := range []Stop{first, second, other, unrelated} {
		device := "Van 1"
		if i > 0 {
			device = "Van 2"
		}
		if err := store.Save(context.Background(), device, Route{ID: int64(i + 1), Name: fmt.Sprintf("Viagem %d", i+1), State: "done", Started: 1609502400000 + int64(i)*86400000, Stops: []Stop{stop}}); err != nil {
			t.Fatal(err)
		}
	}
	get := func(path string) string {
		t.Helper()
		resp := doBasic(t, "GET", srv.URL+path, nil)
		defer resp.Body.Close()
		body, err := io.ReadAll(resp.Body)
		if err != nil || resp.StatusCode != 200 {
			t.Fatalf("%s: %d %v", path, resp.StatusCode, err)
		}
		return string(body)
	}
	index := get("/relatorios/cliente?busca=Jose")
	if strings.Count(index, `class="client-result"`) != 2 || !strings.Contains(index, `value="Jose"`) {
		t.Fatal("lista de clientes ou busca incorreta")
	}
	for _, path := range []string{"/", "/clientes", "/produtos", "/relatorios", "/relatorios/cliente", "/parear"} {
		page := get(path)
		if strings.Count(page, `class="nav-icon"`) != 6 || !strings.Contains(page, `class="nav active" href="`+path+`" aria-current="page"`) || !strings.Contains(page, `href="/relatorios/cliente"`) {
			t.Fatal("menu ou página ativa incorreta em " + path)
		}
	}
	path := clientLink(first.Name, first.Address, true)
	report := get(path)
	for _, want := range []string{"01/01/2021 a 02/01/2021", "Van 1", "Van 2", "1 bolo", "2 pães", "saída da fábrica 4", "<b>5</b> caixas deixadas", "Imprimir / PDF", "Ver todos os endereços"} {
		if !strings.Contains(report, want) {
			t.Errorf("faltou %q", want)
		}
	}
	csv := get(strings.Replace(path, "cliente?", "cliente.csv?", 1))
	for _, body := range []string{report, csv} {
		if strings.Contains(body, "Outra filial") || strings.Contains(body, "Não incluir") || !strings.Contains(body, "1 bolo") || !strings.Contains(body, "2 pães") {
			t.Error("filtro de endereço incorreto")
		}
	}
	all := get(clientURL(first))
	if !strings.Contains(all, "Outra filial") || strings.Contains(all, "Não incluir") || strings.Count(all, `class="panel client-visit"`) != 3 {
		t.Fatal("histórico completo incorreto")
	}
}

func TestFullHistoryIncludesOldStopsWithoutAddressAndAllDays(t *testing.T) {
	srv, store := testServer(t)
	for i := 0; i < 15; i++ {
		stop := Stop{Name: "Mercado Antigo", Address: "Rua do Mercado", Status: "done", Note: fmt.Sprintf("registro %02d", i)}
		if i == 0 {
			stop.Address = ""
		}
		if i == 14 {
			stop.Name = "Padaria do Bairro"
		}
		r := Route{ID: int64(i + 1), Name: "Rota diária", State: "done", Started: 1609502400000 + int64(i)*86400000, Stops: []Stop{stop}}
		if err := store.Save(context.Background(), "Van 1", r); err != nil {
			t.Fatal(err)
		}
	}
	for _, tc := range []struct {
		path  string
		count int
		want  string
	}{
		{"/relatorios/cliente?nome=Mercado+Antigo", 14, "14 registros em 14 dias"},
		{"/relatorios/cliente?todos=1", 15, "15 registros em 15 dias"},
		{"/relatorios/cliente.csv?todos=1", 15, "Padaria do Bairro"},
	} {
		res := doBasic(t, "GET", srv.URL+tc.path, nil)
		b, err := io.ReadAll(res.Body)
		res.Body.Close()
		text := string(b)
		if err != nil || res.StatusCode != 200 || strings.Count(text, "registro ") != tc.count || !strings.Contains(text, "registro 00") || !strings.Contains(text, tc.want) {
			t.Errorf("incompleto: %s (%d registros)", tc.path, strings.Count(text, "registro "))
		}
	}
}
