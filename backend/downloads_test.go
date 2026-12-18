package main

import (
	"archive/zip"
	"bytes"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestPublishedAPKs(t *testing.T) {
	var releases []apkRelease
	for _, tag := range []string{"v1.0.9", "capacitor-v2.0.1", "v1.0.10", "v1.1.0", "v1.2.0"} {
		name := strings.Replace(strings.TrimPrefix(tag, "v"), "capacitor-v", "Capacitor-", 1)
		var release apkRelease
		raw := fmt.Sprintf(`{"tag_name":%q,"prerelease":%t,"draft":%t,"assets":[{"name":"SaintDeni-Rotas-%s-debug.apk","state":"uploaded","size":50,"digest":"sha256:%s"}]}`, tag, tag == "v1.1.0", tag == "v1.2.0", name, strings.Repeat("a", 64))
		if err := json.Unmarshal([]byte(raw), &release); err != nil {
			t.Fatal(err)
		}
		releases = append(releases, release)
	}
	if latestAPK(releases, "nativo").Version != "1.0.10" || latestAPK(releases, "capacitor").Version != "2.0.1" {
		t.Fatal("versão incorreta ou mistura de canais")
	}
	releases[2].Assets[0].Digest = ""
	if latestAPK(releases, "nativo").Version != "1.0.9" {
		t.Fatal("aceitou APK sem hash")
	}
}

func TestAPKDownload(t *testing.T) {
	s := &Server{apkDir: t.TempDir()}
	var data bytes.Buffer
	z := zip.NewWriter(&data)
	if _, err := z.Create("AndroidManifest.xml"); err != nil {
		t.Fatal(err)
	}
	if err := z.Close(); err != nil {
		t.Fatal(err)
	}
	file := apkFile{Version: "1.0.2", Size: int64(data.Len()), SHA256: fmt.Sprintf("%x", sha256.Sum256(data.Bytes()))}
	if err := installAPK(s.apkDir, "nativo", file, bytes.NewReader(data.Bytes())); err != nil {
		t.Fatal(err)
	}
	file.Version = "1.0.3"
	file.SHA256 = strings.Repeat("0", 64)
	if installAPK(s.apkDir, "nativo", file, bytes.NewReader(data.Bytes())) == nil {
		t.Fatal("aceitou hash inválido")
	}
	for path, code := range map[string]int{"nativo": 200, "capacitor": 404, "acesso.json": 404} {
		w := httptest.NewRecorder()
		s.Handler().ServeHTTP(w, httptest.NewRequest("GET", "/baixar/"+path, nil))
		if w.Code != code {
			t.Fatalf("%s: %d", path, w.Code)
		}
		if code == 200 && (!bytes.Equal(w.Body.Bytes(), data.Bytes()) || !strings.Contains(w.Header().Get("Content-Disposition"), "nativo-1.0.2.apk") || w.Header().Get("Cache-Control") != "no-store") {
			t.Fatal("download incorreto")
		}
	}
}
