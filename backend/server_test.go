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
	for _, want := range []string{"Data;Rota;Saída", "Padaria Central", "Confeitaria", "Pago;Dinheiro", "concluída às 07:41", "Dinheiro", "R$"} {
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
	if len(rows) != 1 || rows[0].Route.Name != "Rota editada" || rows[0].Route.Stops[0].Cash != 3000 {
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
