package main

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestManagerCanDownloadConsistentBackup(t *testing.T) {
	srv, store := testServer(t)
	for _, page := range []string{"/", "/relatorios"} {
		resp := doBasic(t, "GET", srv.URL+page, nil)
		html, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		if !bytes.Contains(html, []byte(`action="/backup"`)) {
			t.Fatalf("sem botão em %s", page)
		}
	}
	for _, tc := range []struct {
		method, site string
		manager      bool
		status       int
	}{
		{"GET", "same-origin", true, 405}, {"POST", "same-origin", false, 303}, {"POST", "cross-site", true, 403},
	} {
		req, _ := http.NewRequest(tc.method, srv.URL+"/backup", nil)
		req.Header.Set("Sec-Fetch-Site", tc.site)
		if tc.manager {
			req.SetBasicAuth("gestor", "secret")
		} else {
			req.Header.Set("Authorization", "Bearer key1")
		}
		client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
		res, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		res.Body.Close()
		if res.StatusCode != tc.status {
			t.Fatalf("acesso indevido: %v %d", tc, res.StatusCode)
		}
	}
	route, err := decodeRoute(strings.NewReader(validRouteJSON))
	if err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	if err = store.Save(ctx, "Van 1", route); err != nil {
		t.Fatal(err)
	}
	res := doBasic(t, "POST", srv.URL+"/backup", nil)
	defer res.Body.Close()
	data, err := io.ReadAll(res.Body)
	if err != nil || res.StatusCode != 200 || !strings.Contains(res.Header.Get("Content-Disposition"), ".db") || !strings.Contains(res.Header.Get("Cache-Control"), "no-store") || !bytes.HasPrefix(data, []byte("SQLite format 3")) {
		t.Fatalf("backup inválido: %d %v", res.StatusCode, err)
	}
	path := filepath.Join(t.TempDir(), "restaurado.db")
	if err = os.WriteFile(path, data, 0600); err != nil {
		t.Fatal(err)
	}
	restored, err := OpenStore(path)
	if err != nil {
		t.Fatal(err)
	}
	defer restored.Close()
	saved, err := restored.Get(ctx, "Van 1", route.ID)
	if err != nil || saved.Route.Name != route.Name || len(saved.Route.Stops) != len(route.Stops) {
		t.Fatalf("viagem não restaurada: %v", err)
	}
}
