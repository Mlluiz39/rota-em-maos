package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"io"
)

const maxStops = 2000

var (
	errRouteID       = errors.New("id da rota inválido")
	errRouteName     = errors.New("nome da rota inválido")
	errRouteState    = errors.New("situação da rota inválida")
	errRouteStops    = errors.New("lista de paradas inválida")
	errRouteStop     = errors.New("parada inválida")
	errRouteTime     = errors.New("horário da posição inválido")
	errRouteCoord    = errors.New("coordenada inválida")
	errRouteTrailing = errors.New("conteúdo extra após o JSON")
)

// Location é a última posição conhecida do aparelho.
type Location struct {
	Lat  float64 `json:"lat"`
	Lon  float64 `json:"lon"`
	Time int64   `json:"time"`
}

// Stop é uma parada do roteiro, no formato enviado pelo aplicativo Android.
type Stop struct {
	Client        int64  `json:"client,omitempty"`
	Name          string `json:"name"`
	Address       string `json:"address,omitempty"`
	ClientNote    string `json:"clientNote,omitempty"`
	Payment       string `json:"payment,omitempty"`
	PaidInPDF     bool   `json:"paidInPdf,omitempty"`
	Status        string `json:"status"`
	Missing       string `json:"missing"`
	Returned      string `json:"returned,omitempty"`
	Note          string `json:"note,omitempty"`
	Cash          int64  `json:"cash"`
	BoxesLeft     int64  `json:"boxesLeft"`
	BoxesBack     int64  `json:"boxesBack"`
	Tray25        int64  `json:"tray25"`
	Tray30        int64  `json:"tray30"`
	Night         int    `json:"night"`
	NightPickup   bool   `json:"-"`
	PlannedCaixa  int64  `json:"plannedCaixa,omitempty"`
	PlannedTela25 int64  `json:"plannedTela25,omitempty"`
	PlannedTela30 int64  `json:"plannedTela30,omitempty"`
	LoadConfirmed bool   `json:"loadConfirmed,omitempty"`
	LoadedCaixa   int64  `json:"loadedCaixa,omitempty"`
	LoadedTela25  int64  `json:"loadedTela25,omitempty"`
	LoadedTela30  int64  `json:"loadedTela30,omitempty"`
	Delivered     int64  `json:"delivered,omitempty"`
	Stopped       int64  `json:"stopped,omitempty"`
}

// Route é o snapshot enviado pelo aplicativo.
type Route struct {
	ID       int64     `json:"id"`
	Name     string    `json:"name"`
	State    string    `json:"state"`
	Started  int64     `json:"started,omitempty"`
	Ended    int64     `json:"ended,omitempty"`
	Location *Location `json:"location,omitempty"`
	Stops    []Stop    `json:"stops"`
}

// decodeRoute lê e valida o snapshot. O limite de tamanho fica no handler.
func decodeRoute(r io.Reader) (Route, error) {
	var route Route
	dec := json.NewDecoder(r)
	if err := dec.Decode(&route); err != nil {
		return Route{}, fmt.Errorf("JSON inválido: %w", err)
	}
	var extra any
	if err := dec.Decode(&extra); err != io.EOF {
		if err == nil {
			return Route{}, errRouteTrailing
		}
		return Route{}, fmt.Errorf("JSON inválido: %w", err)
	}
	if err := route.validate(); err != nil {
		return Route{}, err
	}
	return route, nil
}

func (r Route) validate() error {
	if r.ID < 0 {
		return errRouteID
	}
	if !validMillis(r.Started) || !validMillis(r.Ended) {
		return errRouteTime
	}
	if r.Name == "" {
		return errRouteName
	}
	switch r.State {
	case "planned", "active", "interrupted", "done":
	default:
		return errRouteState
	}
	if err := r.Location.validate(); err != nil {
		return err
	}
	if r.Stops == nil {
		return errRouteStops
	}
	if len(r.Stops) > maxStops {
		return errRouteStops
	}
	for _, s := range r.Stops {
		if err := s.validate(); err != nil {
			return err
		}
	}
	return nil
}

func validMillis(value int64) bool {
	return value >= 0 && value <= 32_503_680_000_000
}

func (l *Location) validate() error {
	if l == nil {
		return nil
	}
	if l.Time < 0 || l.Time > 32_503_680_000_000 {
		return errRouteTime
	}
	if l.Lat < -90 || l.Lat > 90 || l.Lon < -180 || l.Lon > 180 {
		return errRouteCoord
	}
	return nil
}

func (s Stop) validate() error {
	if s.Name == "" {
		return errRouteStop
	}
	if !validMillis(s.Delivered) || !validMillis(s.Stopped) {
		return errRouteTime
	}
	switch s.Status {
	case "pending", "done", "partial", "failed", "closed", "later":
	default:
		return errRouteStop
	}
	if s.Night != -1 && s.Night != 0 && s.Night != 1 {
		return errRouteStop
	}
	if s.Cash < 0 || s.BoxesLeft < 0 || s.BoxesBack < 0 || s.Tray25 < 0 || s.Tray30 < 0 ||
		s.PlannedCaixa < 0 || s.PlannedTela25 < 0 || s.PlannedTela30 < 0 ||
		s.LoadedCaixa < 0 || s.LoadedTela25 < 0 || s.LoadedTela30 < 0 {
		return errRouteStop
	}
	return nil
}

// marshalStable evita HTML e mantém o payload compacto no banco.
func marshalStable(v any) ([]byte, error) {
	var buf bytes.Buffer
	enc := json.NewEncoder(&buf)
	enc.SetEscapeHTML(false)
	if err := enc.Encode(v); err != nil {
		return nil, err
	}
	return bytes.TrimRight(buf.Bytes(), "\n"), nil
}
