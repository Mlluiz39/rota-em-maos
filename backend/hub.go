package main

import "sync"

type sseMessage struct {
	event string
	data  []byte
}

type subscriber struct {
	ch     chan sseMessage
	live   bool
	device string
	route  int64
}

type hub struct {
	mu   sync.Mutex
	subs map[*subscriber]struct{}
}

func newHub() *hub {
	return &hub{subs: make(map[*subscriber]struct{})}
}

func (h *hub) subscribe(live bool, device string, route int64) (*subscriber, func()) {
	s := &subscriber{
		ch:     make(chan sseMessage, 8),
		live:   live,
		device: device,
		route:  route,
	}
	h.mu.Lock()
	h.subs[s] = struct{}{}
	h.mu.Unlock()
	return s, func() {
		h.mu.Lock()
		delete(h.subs, s)
		h.mu.Unlock()
	}
}

func (h *hub) publishPanel(data []byte) int {
	return h.publish(func(s *subscriber) bool { return !s.live }, sseMessage{event: "painel", data: data})
}

func (h *hub) publishLive(device string, route int64, data []byte) int {
	return h.publish(func(s *subscriber) bool {
		return s.live && s.device == device && s.route == route
	}, sseMessage{event: "posicao", data: data})
}

func (h *hub) publish(match func(*subscriber) bool, msg sseMessage) int {
	h.mu.Lock()
	defer h.mu.Unlock()
	sent := 0
	for s := range h.subs {
		if !match(s) {
			continue
		}
		select {
		case s.ch <- msg:
			sent++
		default:
			// Cliente lento: descarta o evento em vez de travar o servidor.
		}
	}
	return sent
}

func (h *hub) dashboardCount() int {
	h.mu.Lock()
	defer h.mu.Unlock()
	n := 0
	for s := range h.subs {
		if !s.live {
			n++
		}
	}
	return n
}

func (h *hub) liveCount(device string, route int64) int {
	h.mu.Lock()
	defer h.mu.Unlock()
	n := 0
	for s := range h.subs {
		if s.live && s.device == device && s.route == route {
			n++
		}
	}
	return n
}
