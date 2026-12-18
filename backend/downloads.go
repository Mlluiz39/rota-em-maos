package main

import (
	"archive/zip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"io/fs"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"
)

const releasesAPI = "https://api.github.com/repos/Mlluiz39/rota-em-maos/releases?per_page=100"
const releaseBase = "https://github.com/Mlluiz39/rota-em-maos/releases/download/"
const maxAPKSize = 128 << 20

type apkRelease struct {
	Tag               string `json:"tag_name"`
	Draft, Prerelease bool
	Assets            []struct {
		Name, Digest, State string
		Size                int64
	}
}

type apkFile struct {
	Version, Path, SHA256 string
	Size                  int64
}

func (a apkFile) MB() string {
	return strings.Replace(fmt.Sprintf("%.1f", float64(a.Size)/1e6), ".", ",", 1)
}

var apkName = regexp.MustCompile(`^(nativo|capacitor)-([0-9]{1,8}\.[0-9]{1,8}\.[0-9]{1,8})-([a-f0-9]{64})\.apk$`)

func newerAPK(a, b string) bool {
	parse := func(v string) []int {
		var parts []int
		for _, p := range strings.Split(v, ".") {
			n, _ := strconv.Atoi(p)
			parts = append(parts, n)
		}
		return parts
	}
	return slices.Compare(parse(a), parse(b)) > 0
}

// Só os arquivos completos, renomeados após a verificação, ficam disponíveis.
func (s *Server) localAPKs() map[string]apkFile {
	files := map[string]apkFile{}
	if s.apkDir == "" {
		return files
	}
	entries, err := os.ReadDir(s.apkDir)
	if err != nil {
		return files
	}
	for _, entry := range entries {
		m := apkName.FindStringSubmatch(entry.Name())
		if m == nil || !entry.Type().IsRegular() || !newerAPK(m[2], files[m[1]].Version) {
			continue
		}
		info, err := entry.Info()
		if err == nil {
			files[m[1]] = apkFile{Version: m[2], Path: filepath.Join(s.apkDir, entry.Name()), SHA256: m[3], Size: info.Size()}
		}
	}
	return files
}

func (s *Server) handleAPK(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	kind := r.PathValue("kind")
	file, ok := s.localAPKs()[kind]
	if !ok {
		http.NotFound(w, r)
		return
	}
	w.Header().Set("Content-Type", "application/vnd.android.package-archive")
	w.Header().Set("Content-Disposition", fmt.Sprintf(`attachment; filename="SaintDeni-%s-%s.apk"`, kind, file.Version))
	w.Header().Set("ETag", `"`+file.SHA256+`"`)
	http.ServeFile(w, r, file.Path)
}

func latestAPK(releases []apkRelease, kind string) apkFile {
	prefix, name := "v", "SaintDeni-Rotas-"
	if kind == "capacitor" {
		prefix, name = "capacitor-v", "SaintDeni-Rotas-Capacitor-"
	}
	var best apkFile
	for _, r := range releases {
		version, ok := strings.CutPrefix(r.Tag, prefix)
		if !ok || r.Draft || r.Prerelease || !newerAPK(version, best.Version) {
			continue
		}
		for _, a := range r.Assets {
			digest, ok := strings.CutPrefix(a.Digest, "sha256:")
			if !ok || a.State != "uploaded" || a.Size <= 0 || a.Size > maxAPKSize || !apkName.MatchString(kind+"-"+version+"-"+digest+".apk") {
				continue
			}
			if a.Name != name+version+"-debug.apk" && a.Name != name+version+"-release.apk" {
				continue
			}
			best = apkFile{Version: version, Path: releaseBase + r.Tag + "/" + a.Name, SHA256: digest, Size: a.Size}
			if strings.HasSuffix(a.Name, "-release.apk") {
				break
			}
		}
	}
	return best
}

func fetchRelease(ctx context.Context, url string) (io.ReadCloser, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "SaintDeni-Painel")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return nil, err
	}
	if res.StatusCode != 200 {
		res.Body.Close()
		return nil, fmt.Errorf("GitHub HTTP %d", res.StatusCode)
	}
	return res.Body, nil
}

func installAPK(dir, kind string, file apkFile, body io.Reader) error {
	tmp, err := os.CreateTemp(dir, ".download-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	hash := sha256.New()
	n, err := io.Copy(io.MultiWriter(tmp, hash), io.LimitReader(body, file.Size+1))
	closeErr := tmp.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	if n != file.Size || hex.EncodeToString(hash.Sum(nil)) != file.SHA256 {
		return fmt.Errorf("tamanho ou SHA-256 incorreto")
	}
	archive, err := zip.OpenReader(tmp.Name())
	if err != nil {
		return err
	}
	_, err = fs.Stat(archive, "AndroidManifest.xml")
	archive.Close()
	if err != nil {
		return err
	}
	return os.Rename(tmp.Name(), filepath.Join(dir, kind+"-"+file.Version+"-"+file.SHA256+".apk"))
}

func (s *Server) refreshAPKs(ctx context.Context) error {
	if err := os.MkdirAll(s.apkDir, 0700); err != nil {
		return err
	}
	body, err := fetchRelease(ctx, releasesAPI)
	if err != nil {
		return err
	}
	var releases []apkRelease
	err = json.NewDecoder(io.LimitReader(body, 8<<20)).Decode(&releases)
	body.Close()
	if err != nil {
		return err
	}
	local := s.localAPKs()
	for _, kind := range []string{"nativo", "capacitor"} {
		next := latestAPK(releases, kind)
		old := local[kind]
		if next.Version == "" || !newerAPK(next.Version, old.Version) {
			continue
		}
		src, err := fetchRelease(ctx, next.Path)
		if err == nil {
			err = installAPK(s.apkDir, kind, next, src)
			src.Close()
		}
		if err != nil {
			log.Printf("APK %s: %v", kind, err)
			continue
		}
		log.Printf("APK %s %s disponível", kind, next.Version)
		if old.Path != "" {
			os.Remove(old.Path)
		}
	}
	return nil
}

func (s *Server) watchAPKs(ctx context.Context) {
	ticker := time.NewTicker(5 * time.Minute)
	defer ticker.Stop()
	for {
		check, cancel := context.WithTimeout(ctx, 2*time.Minute)
		err := s.refreshAPKs(check)
		cancel()
		if err != nil {
			log.Printf("consulta de APKs: %v", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
		}
	}
}
