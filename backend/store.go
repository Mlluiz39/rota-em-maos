package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/url"
	"os"
	"path/filepath"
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
	return s, nil
}

func (s *Store) init() error {
	_, err := s.db.Exec(`
		CREATE TABLE IF NOT EXISTS routes(
			device  TEXT    NOT NULL,
			id      INTEGER NOT NULL,
			updated INTEGER NOT NULL,
			payload TEXT    NOT NULL,
			PRIMARY KEY(device, id)
		);
		CREATE INDEX IF NOT EXISTS routes_updated ON routes(updated DESC);
	`)
	return err
}

func (s *Store) Close() error { return s.db.Close() }

// Save grava o snapshot e preserva a posição mais nova já conhecida.
func (s *Store) Save(ctx context.Context, device string, route Route) error {
	s.writeMu.Lock()
	defer s.writeMu.Unlock()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()

	var oldPayload string
	err = tx.QueryRowContext(ctx, `SELECT payload FROM routes WHERE device=? AND id=?`, device, route.ID).Scan(&oldPayload)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return err
	}
	if err == nil {
		var old Route
		if json.Unmarshal([]byte(oldPayload), &old) == nil && old.Location != nil {
			if route.Location == nil || old.Location.Time > route.Location.Time {
				route.Location = old.Location
			}
		}
	}

	payload, err := marshalStable(route)
	if err != nil {
		return err
	}
	_, err = tx.ExecContext(ctx, `
		INSERT INTO routes(device, id, updated, payload) VALUES(?,?,?,?)
		ON CONFLICT(device, id) DO UPDATE SET updated=excluded.updated, payload=excluded.payload
	`, device, route.ID, time.Now().Unix(), string(payload))
	if err != nil {
		return err
	}
	return tx.Commit()
}

func (s *Store) List(ctx context.Context) ([]StoredRoute, error) {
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
	return StoredRoute{Device: device, Updated: updated, Route: route}, nil
}
