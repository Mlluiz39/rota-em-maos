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

func TestStoreRecordsVersionsAndStopEvents(t *testing.T) {
	store, err := OpenStore(filepath.Join(t.TempDir(), "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ctx := context.Background()

	route := sampleRoute(10, 100)
	if err := store.Save(ctx, "Van 1", route); err != nil {
		t.Fatal(err)
	}
	route.Stops[0].Status = "done"
	route.Stops[0].Payment = "PIX"
	route.Stops[0].Cash = 2500
	if err := store.Save(ctx, "Van 1", route); err != nil {
		t.Fatal(err)
	}
	versions, err := store.VersionCounts(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if got := versions[pointKey("Van 1", 10)]; got != 2 {
		t.Fatalf("esperava 2 versões, veio %d", got)
	}
	events, err := store.StopEvents(ctx, "Van 1", 10, 20)
	if err != nil {
		t.Fatal(err)
	}
	fields := map[string]stopEvent{}
	for _, e := range events {
		fields[e.Field] = e
	}
	if e, ok := fields["Situação"]; !ok || e.Before != "Pendente" || e.After != "Entregue" {
		t.Fatalf("evento de situação inesperado: %+v", e)
	}
	if e, ok := fields["Pagamento"]; !ok || e.After != "PIX" {
		t.Fatalf("evento de pagamento inesperado: %+v", e)
	}
	if e, ok := fields["Dinheiro"]; !ok || e.After != "R$ 25,00" {
		t.Fatalf("evento de dinheiro inesperado: %+v", e)
	}
}

func TestDeleteDeviceDataRemovesEverything(t *testing.T) {
	store, err := OpenStore(filepath.Join(t.TempDir(), "rotas.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ctx := context.Background()
	if err := store.Save(ctx, "Motorista 1", sampleRoute(1, 100)); err != nil {
		t.Fatal(err)
	}
	count, err := store.DeleteDeviceData(ctx, "Motorista 1")
	if err != nil {
		t.Fatal(err)
	}
	if count != 1 {
		t.Fatalf("rotas removidas: %d", count)
	}
	if rows, err := store.List(ctx); err != nil || len(rows) != 0 {
		t.Fatalf("sobrou rota: %v %v", rows, err)
	}
	if versions, _ := store.VersionCounts(ctx); len(versions) != 0 {
		t.Fatalf("sobrou versão: %v", versions)
	}
	if events, _ := store.AllStopEvents(ctx, "", 0, 100); len(events) != 0 {
		t.Fatalf("sobrou evento: %v", events)
	}
}
