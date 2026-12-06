package main

import (
	"context"
	"path/filepath"
	"testing"
)

func sampleRoute(id int64, locTime int64) Route {
	return Route{
		ID:    id,
		Name:  "Rota teste",
		State: "active",
		Location: &Location{
			Lat:  -23.6,
			Lon:  -46.4,
			Time: locTime,
		},
		Stops: []Stop{{
			Name: "Cliente", Status: "pending", Night: -1,
		}},
	}
}

func TestStoreSaveKeepsNewestLocation(t *testing.T) {
	store, err := OpenStore(filepath.Join(t.TempDir(), "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ctx := context.Background()

	if err := store.Save(ctx, "Van 1", sampleRoute(1, 200)); err != nil {
		t.Fatal(err)
	}
	if err := store.Save(ctx, "Van 1", sampleRoute(1, 100)); err != nil {
		t.Fatal(err)
	}
	row, err := store.Get(ctx, "Van 1", 1)
	if err != nil {
		t.Fatal(err)
	}
	if row.Route.Location == nil || row.Route.Location.Time != 200 {
		t.Fatalf("posição antiga sobrescreveu a nova: %+v", row.Route.Location)
	}

	if err := store.Save(ctx, "Van 1", sampleRoute(1, 300)); err != nil {
		t.Fatal(err)
	}
	row, err = store.Get(ctx, "Van 1", 1)
	if err != nil {
		t.Fatal(err)
	}
	if row.Route.Location.Time != 300 {
		t.Fatalf("posição nova não foi gravada: %+v", row.Route.Location)
	}
	if row.Route.Name != "Rota teste" || len(row.Route.Stops) != 1 {
		t.Fatalf("payload perdido: %+v", row.Route)
	}
	counts, err := store.PointCounts(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if got := counts[pointKey("Van 1", 1)]; got != 2 {
		t.Fatalf("esperava 2 pontos históricos, veio %d", got)
	}
}

func TestStoreListAndNotFound(t *testing.T) {
	store, err := OpenStore(filepath.Join(t.TempDir(), "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ctx := context.Background()

	if _, err := store.Get(ctx, "Van 1", 99); err != errNotFound {
		t.Fatalf("esperava errNotFound, veio %v", err)
	}
	if err := store.Save(ctx, "Van 1", sampleRoute(1, 100)); err != nil {
		t.Fatal(err)
	}
	if err := store.Save(ctx, "Van 2", sampleRoute(2, 200)); err != nil {
		t.Fatal(err)
	}
	rows, err := store.List(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if len(rows) != 2 {
		t.Fatalf("esperava 2 rotas, veio %d", len(rows))
	}
}
