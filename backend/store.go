package main

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	_ "modernc.org/sqlite"
)

var errNotFound = errors.New("rota não encontrada")

// StoredRoute é uma linha da tabela routes.
type StoredRoute struct {
	Device  string
	Updated int64
	Route   Route
}

// Store concentra o SQLite. A escrita é serializada para evitar "database is locked".
type Store struct {
	db      *sql.DB
	writeMu sync.Mutex
}

func OpenStore(path string) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	abs, err := filepath.Abs(path)
	if err != nil {
		return nil, err
	}
	u := &url.URL{Scheme: "file", Path: abs}
	q := u.Query()
	q.Add("_pragma", "journal_mode(WAL)")
	q.Add("_pragma", "busy_timeout(5000)")
	q.Add("_pragma", "synchronous(NORMAL)")
	q.Add("_pragma", "foreign_keys(1)")
	u.RawQuery = q.Encode()

	db, err := sql.Open("sqlite", u.String())
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(4)
	db.SetMaxIdleConns(4)
	db.SetConnMaxLifetime(0)
	if err := db.Ping(); err != nil {
		db.Close()
		return nil, err
	}
	s := &Store{db: db}
	if err := s.init(); err != nil {
		db.Close()
		return nil, err
	}
	if err := s.initCatalog(); err != nil {
		db.Close()
		return nil, err
	}
	return s, nil
}

func (s *Store) init() error {
	_, err := s.db.Exec(`
		CREATE TABLE IF NOT EXISTS directory_clients(
            id TEXT PRIMARY KEY NOT NULL DEFAULT (lower(hex(randomblob(16)))),
            name TEXT NOT NULL, address TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL,
            revision INTEGER NOT NULL DEFAULT 1
        );
        CREATE TABLE IF NOT EXISTS routes(
			device  TEXT    NOT NULL,
			id      INTEGER NOT NULL,
			updated INTEGER NOT NULL,
			payload TEXT    NOT NULL,
			PRIMARY KEY(device, id)
		);
		CREATE INDEX IF NOT EXISTS routes_updated ON routes(updated DESC);
		CREATE TABLE IF NOT EXISTS route_points(
			device   TEXT    NOT NULL,
			route_id INTEGER NOT NULL,
			time     INTEGER NOT NULL,
			lat      REAL    NOT NULL,
			lon      REAL    NOT NULL,
			received INTEGER NOT NULL,
			PRIMARY KEY(device, route_id, time)
		);
		CREATE INDEX IF NOT EXISTS route_points_route ON route_points(device, route_id, time);
		CREATE TABLE IF NOT EXISTS route_versions(
			id       INTEGER PRIMARY KEY,
			device   TEXT    NOT NULL,
			route_id INTEGER NOT NULL,
			received INTEGER NOT NULL,
			hash     TEXT    NOT NULL,
			payload  TEXT    NOT NULL
		);
		CREATE INDEX IF NOT EXISTS route_versions_route ON route_versions(device, route_id, id);
		CREATE TABLE IF NOT EXISTS stop_events(
			id       INTEGER PRIMARY KEY,
			device   TEXT    NOT NULL,
			route_id INTEGER NOT NULL,
			client   INTEGER NOT NULL DEFAULT 0,
			name     TEXT    NOT NULL,
			field    TEXT    NOT NULL,
			before   TEXT    NOT NULL DEFAULT '',
			after    TEXT    NOT NULL DEFAULT '',
			received INTEGER NOT NULL
		);
		CREATE INDEX IF NOT EXISTS stop_events_route ON stop_events(device, route_id, id);
	
		CREATE TABLE IF NOT EXISTS route_templates(
			device TEXT NOT NULL,
			id INTEGER PRIMARY KEY AUTOINCREMENT,
			name TEXT NOT NULL,
			created INTEGER NOT NULL,
			updated INTEGER NOT NULL,
			UNIQUE(device, name)
		);
		CREATE TABLE IF NOT EXISTS route_template_items(
			device TEXT NOT NULL,
			template INTEGER NOT NULL,
			position INTEGER NOT NULL,
			directory_id TEXT NOT NULL DEFAULT '',
			name TEXT NOT NULL,
			address TEXT NOT NULL DEFAULT '',
			caixa INTEGER NOT NULL DEFAULT 0,
			tela25 INTEGER NOT NULL DEFAULT 0,
			tela30 INTEGER NOT NULL DEFAULT 0,
			PRIMARY KEY(device, template, position)
		);
`)
	if err != nil {
		return err
	}
	var exists bool
	if err := s.db.QueryRow("SELECT EXISTS(SELECT 1 FROM pragma_table_info('directory_clients') WHERE name='night_pickup')").Scan(&exists); err != nil {
		return err
	}
	if !exists {
		_, err = s.db.Exec("ALTER TABLE directory_clients ADD COLUMN night_pickup INTEGER NOT NULL DEFAULT 0")
	}
	return err
}

func (s *Store) Close() error { return s.db.Close() }

// Save grava o snapshot, o histórico de GPS e a auditoria de alterações.
func (s *Store) Save(ctx context.Context, device string, route Route) error {
	s.writeMu.Lock()
	defer s.writeMu.Unlock()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()

	var (
		oldPayload string
		old        Route
		hadOld     bool
	)
	err = tx.QueryRowContext(ctx, `SELECT payload FROM routes WHERE device=? AND id=?`, device, route.ID).Scan(&oldPayload)
	if err == nil {
		hadOld = true
		if json.Unmarshal([]byte(oldPayload), &old) == nil && old.Location != nil {
			if route.Location == nil || old.Location.Time > route.Location.Time {
				route.Location = old.Location
			}
		}
	} else if !errors.Is(err, sql.ErrNoRows) {
		return err
	}

	payload, err := marshalStable(route)
	if err != nil {
		return err
	}
	now := time.Now().Unix()

	// A posição muda a cada 5 s; ela entra em route_points, não em uma versão nova.
	var lastHash string
	err = tx.QueryRowContext(ctx, `SELECT hash FROM route_versions WHERE device=? AND route_id=? ORDER BY id DESC LIMIT 1`, device, route.ID).Scan(&lastHash)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return err
	}
	hash := operationalHash(route)
	if errors.Is(err, sql.ErrNoRows) || lastHash != hash {
		if _, err := tx.ExecContext(ctx, `
			INSERT INTO route_versions(device, route_id, received, hash, payload) VALUES(?,?,?,?,?)
		`, device, route.ID, now, hash, string(payload)); err != nil {
			return err
		}
	}
	if hadOld {
		if err := insertStopEvents(ctx, tx, device, route, old, now); err != nil {
			return err
		}
	}

	if _, err := tx.ExecContext(ctx, `
		INSERT INTO routes(device, id, updated, payload) VALUES(?,?,?,?)
		ON CONFLICT(device, id) DO UPDATE SET updated=excluded.updated, payload=excluded.payload
	`, device, route.ID, now, string(payload)); err != nil {
		return err
	}
	if route.Location != nil {
		if _, err := tx.ExecContext(ctx, `
			INSERT OR IGNORE INTO route_points(device, route_id, time, lat, lon, received)
			VALUES(?,?,?,?,?,?)
		`, device, route.ID, route.Location.Time, route.Location.Lat, route.Location.Lon, now); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func operationalHash(route Route) string {
	copyRoute := route
	copyRoute.Location = nil
	data, _ := marshalStable(copyRoute)
	sum := sha256.Sum256(data)
	return hex.EncodeToString(sum[:])
}

type stopEvent struct {
	Device   string
	RouteID  int64
	Client   int64
	Name     string
	Field    string
	Before   string
	After    string
	Received int64
}

func stopKey(s Stop, index int) string {
	if s.Client > 0 {
		return fmt.Sprintf("c:%d", s.Client)
	}
	return "n:" + strings.ToLower(strings.TrimSpace(s.Name))
}

func insertStopEvents(ctx context.Context, tx *sql.Tx, device string, route Route, old Route, now int64) error {
	oldByKey := map[string]Stop{}
	oldByName := map[string]bool{}
	for i, s := range old.Stops {
		oldByKey[stopKey(s, i)] = s
		oldByName[normalizeName(s.Name)] = true
	}
	newByName := map[string]bool{}
	newByKey := map[string]bool{}
	for i, s := range route.Stops {
		newByName[normalizeName(s.Name)] = true
		newByKey[stopKey(s, i)] = true
	}

	for i, s := range route.Stops {
		before, ok := oldByKey[stopKey(s, i)]
		if !ok {
			// Compatibilidade com payloads antigos, que não tinham o id do cliente.
			for _, candidate := range old.Stops {
				if strings.EqualFold(strings.TrimSpace(candidate.Name), strings.TrimSpace(s.Name)) {
					before, ok = candidate, true
					break
				}
			}
		}
		if !ok {
			if err := addStopEvent(ctx, tx, device, route.ID, s, "Parada", "", "adicionada", now); err != nil {
				return err
			}
			continue
		}
		events := []struct {
			field  string
			before string
			after  string
		}{
			{"Cliente", before.Name, s.Name},
			{"Endereço", display(before.Address), display(s.Address)},
			{"Situação", statusLabel(before.Status), statusLabel(s.Status)},
			{"Pagamento", paymentLabel(before.Payment), paymentLabel(s.Payment)},
			{"Dinheiro", money(before.Cash), money(s.Cash)},
			{"Falta", display(before.Missing), display(s.Missing)},
			{"Devolução", display(before.Returned), display(s.Returned)},
			{"Caixas deixadas", fmt.Sprintf("%d", before.BoxesLeft), fmt.Sprintf("%d", s.BoxesLeft)},
			{"Caixas recolhidas", fmt.Sprintf("%d", before.BoxesBack), fmt.Sprintf("%d", s.BoxesBack)},
			{"Telas 25", fmt.Sprintf("%d", before.Tray25), fmt.Sprintf("%d", s.Tray25)},
			{"Telas 30", fmt.Sprintf("%d", before.Tray30), fmt.Sprintf("%d", s.Tray30)},
			{"Telas à noite", nightLabel(before.Night), nightLabel(s.Night)},
		}
		for _, e := range events {
			if e.before == e.after {
				continue
			}
			if err := addStopEvent(ctx, tx, device, route.ID, s, e.field, e.before, e.after, now); err != nil {
				return err
			}
		}
	}

	for i, s := range old.Stops {
		if newByKey[stopKey(s, i)] || newByName[normalizeName(s.Name)] {
			continue
		}
		if err := addStopEvent(ctx, tx, device, route.ID, s, "Parada", "presente", "removida", now); err != nil {
			return err
		}
	}
	return nil
}

func addStopEvent(ctx context.Context, tx *sql.Tx, device string, routeID int64, s Stop, field, before, after string, now int64) error {
	_, err := tx.ExecContext(ctx, `
		INSERT INTO stop_events(device, route_id, client, name, field, before, after, received)
		VALUES(?,?,?,?,?,?,?,?)
	`, device, routeID, s.Client, s.Name, field, before, after, now)
	return err
}

func normalizeName(name string) string {
	return strings.ToLower(strings.TrimSpace(name))
}

func display(value string) string {
	if strings.TrimSpace(value) == "" {
		return "—"
	}
	return value
}

func paymentLabel(value string) string {
	if strings.TrimSpace(value) == "" {
		return "Não informado"
	}
	return value
}

// PointCounts devolve quantos pontos de GPS cada rota acumulou.
func (s *Store) PointCounts(ctx context.Context) (map[string]int, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT device, route_id, COUNT(*) FROM route_points GROUP BY device, route_id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	counts := map[string]int{}
	for rows.Next() {
		var device string
		var id int64
		var n int
		if err := rows.Scan(&device, &id, &n); err != nil {
			return nil, err
		}
		counts[pointKey(device, id)] = n
	}
	return counts, rows.Err()
}

func pointKey(device string, id int64) string {
	return fmt.Sprintf("%s|%d", device, id)
}

func (s *Store) List(ctx context.Context) ([]StoredRoute, error) {
	pickups, err := s.nightPickups(ctx)
	if err != nil {
		return nil, err
	}
	rows, err := s.db.QueryContext(ctx, `SELECT device, updated, payload FROM routes ORDER BY updated DESC`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []StoredRoute
	for rows.Next() {
		var (
			device  string
			updated int64
			payload string
		)
		if err := rows.Scan(&device, &updated, &payload); err != nil {
			return nil, err
		}
		var route Route
		if err := json.Unmarshal([]byte(payload), &route); err != nil {
			log.Printf("rota corrompida ignorada device=%q id?: %v", device, err)
			continue
		}
		pickups.apply(&route)
		out = append(out, StoredRoute{Device: device, Updated: updated, Route: route})
	}
	return out, rows.Err()
}

func (s *Store) Get(ctx context.Context, device string, id int64) (StoredRoute, error) {
	var (
		updated int64
		payload string
	)
	err := s.db.QueryRowContext(ctx, `SELECT updated, payload FROM routes WHERE device=? AND id=?`, device, id).Scan(&updated, &payload)
	if errors.Is(err, sql.ErrNoRows) {
		return StoredRoute{}, errNotFound
	}
	if err != nil {
		return StoredRoute{}, err
	}
	var route Route
	if err := json.Unmarshal([]byte(payload), &route); err != nil {
		return StoredRoute{}, fmt.Errorf("payload inválido: %w", err)
	}
	pickups, err := s.nightPickups(ctx)
	if err != nil {
		return StoredRoute{}, err
	}
	pickups.apply(&route)
	return StoredRoute{Device: device, Updated: updated, Route: route}, nil
}

// VersionCounts devolve quantas versões operacionais cada rota teve.
func (s *Store) VersionCounts(ctx context.Context) (map[string]int, error) {
	return s.groupCounts(ctx, `SELECT device, route_id, COUNT(*) FROM route_versions GROUP BY device, route_id`)
}

// EventCounts devolve quantas alterações de parada cada rota teve.
func (s *Store) EventCounts(ctx context.Context) (map[string]int, error) {
	return s.groupCounts(ctx, `SELECT device, route_id, COUNT(*) FROM stop_events GROUP BY device, route_id`)
}

func (s *Store) groupCounts(ctx context.Context, query string) (map[string]int, error) {
	rows, err := s.db.QueryContext(ctx, query)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	counts := map[string]int{}
	for rows.Next() {
		var device string
		var id int64
		var n int
		if err := rows.Scan(&device, &id, &n); err != nil {
			return nil, err
		}
		counts[pointKey(device, id)] = n
	}
	return counts, rows.Err()
}

func (s *Store) StopEvents(ctx context.Context, device string, id int64, limit int) ([]stopEvent, error) {
	if limit <= 0 {
		limit = 50
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT device, route_id, client, name, field, before, after, received
		FROM stop_events WHERE device=? AND route_id=? ORDER BY id DESC LIMIT ?
	`, device, id, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []stopEvent
	for rows.Next() {
		var e stopEvent
		if err := rows.Scan(&e.Device, &e.RouteID, &e.Client, &e.Name, &e.Field, &e.Before, &e.After, &e.Received); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

func (s *Store) AllStopEvents(ctx context.Context, device string, id int64, limit int) ([]stopEvent, error) {
	if limit <= 0 {
		limit = 20000
	}
	query := `SELECT device, route_id, client, name, field, before, after, received FROM stop_events`
	args := []any{}
	if device != "" && id > 0 {
		query += ` WHERE device=? AND route_id=?`
		args = append(args, device, id)
	}
	query += ` ORDER BY id DESC LIMIT ?`
	args = append(args, limit)
	rows, err := s.db.QueryContext(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []stopEvent
	for rows.Next() {
		var e stopEvent
		if err := rows.Scan(&e.Device, &e.RouteID, &e.Client, &e.Name, &e.Field, &e.Before, &e.After, &e.Received); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

type Point struct {
	Time     int64
	Lat      float64
	Lon      float64
	Received int64
}

func (s *Store) Points(ctx context.Context, device string, id int64) ([]Point, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT time, lat, lon, received FROM route_points
		WHERE device=? AND route_id=? ORDER BY time
	`, device, id)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Point
	for rows.Next() {
		var p Point
		if err := rows.Scan(&p.Time, &p.Lat, &p.Lon, &p.Received); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}

// DevicesWithData lista nomes que ainda têm rotas/auditoria no banco.
func (s *Store) DevicesWithData(ctx context.Context) ([]string, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT DISTINCT device FROM routes ORDER BY device`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var name string
		if err := rows.Scan(&name); err != nil {
			return nil, err
		}
		out = append(out, name)
	}
	return out, rows.Err()
}

// DeleteDeviceData remove todo o histórico operacional de um aparelho.
// O acesso em acesso.json não é alterado.
func (s *Store) DeleteDeviceData(ctx context.Context, device string) (int64, error) {
	if strings.TrimSpace(device) == "" {
		return 0, errors.New("informe o aparelho")
	}
	s.writeMu.Lock()
	defer s.writeMu.Unlock()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()

	var routes int64
	if err := tx.QueryRowContext(ctx, `SELECT COUNT(*) FROM routes WHERE device=?`, device).Scan(&routes); err != nil {
		return 0, err
	}
	for _, table := range []string{"stop_events", "route_versions", "route_points", "routes"} {
		if _, err := tx.ExecContext(ctx, `DELETE FROM `+table+` WHERE device=?`, device); err != nil {
			return 0, err
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	return routes, nil
}

// UpdateRoute salva uma edição do relatório sem mover a posição nem
// atualizar a data de recebimento; a alteração fica na auditoria.
func (s *Store) UpdateRoute(ctx context.Context, device string, route Route) error {
	if err := route.validate(); err != nil {
		return err
	}
	s.writeMu.Lock()
	defer s.writeMu.Unlock()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()

	var oldPayload string
	if err := tx.QueryRowContext(ctx, `SELECT payload FROM routes WHERE device=? AND id=?`, device, route.ID).Scan(&oldPayload); err != nil {
		return err
	}
	var old Route
	if err := json.Unmarshal([]byte(oldPayload), &old); err != nil {
		return err
	}
	// A localização não é editada no relatório.
	route.Location = old.Location
	payload, err := marshalStable(route)
	if err != nil {
		return err
	}
	now := time.Now().Unix()
	var lastHash string
	err = tx.QueryRowContext(ctx, `SELECT hash FROM route_versions WHERE device=? AND route_id=? ORDER BY id DESC LIMIT 1`, device, route.ID).Scan(&lastHash)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return err
	}
	hash := operationalHash(route)
	if errors.Is(err, sql.ErrNoRows) || lastHash != hash {
		if _, err := tx.ExecContext(ctx, `INSERT INTO route_versions(device, route_id, received, hash, payload) VALUES(?,?,?,?,?)`, device, route.ID, now, hash, string(payload)); err != nil {
			return err
		}
	}
	if err := insertStopEvents(ctx, tx, device, route, old, now); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `UPDATE routes SET payload=? WHERE device=? AND id=?`, string(payload), device, route.ID); err != nil {
		return err
	}
	return tx.Commit()
}

// DeleteRoute apaga uma viagem e todo o histórico ligado a ela.
func (s *Store) DeleteRoute(ctx context.Context, device string, id int64) (bool, error) {
	s.writeMu.Lock()
	defer s.writeMu.Unlock()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return false, err
	}
	defer tx.Rollback()
	res, err := tx.ExecContext(ctx, `DELETE FROM routes WHERE device=? AND id=?`, device, id)
	if err != nil {
		return false, err
	}
	n, _ := res.RowsAffected()
	for _, table := range []string{"stop_events", "route_versions", "route_points"} {
		if _, err := tx.ExecContext(ctx, `DELETE FROM `+table+` WHERE device=? AND route_id=?`, device, id); err != nil {
			return false, err
		}
	}
	if err := tx.Commit(); err != nil {
		return false, err
	}
	return n > 0, nil
}

// ClearReports apaga todas as viagens, pontos e auditoria, mantendo os acessos.
func (s *Store) ClearReports(ctx context.Context) error {
	s.writeMu.Lock()
	defer s.writeMu.Unlock()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, table := range []string{"stop_events", "route_versions", "route_points", "routes"} {
		if _, err := tx.ExecContext(ctx, `DELETE FROM `+table); err != nil {
			return err
		}
	}
	return tx.Commit()
}
