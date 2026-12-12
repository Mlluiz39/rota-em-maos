package main

import (
	"net/http"
)

// Página fora do escopo /motorista/ para conseguir remover o service worker
// antigo mesmo quando a instalação está presa em um cache anterior.
func (s *Server) handlePWAUpdate(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", "GET")
		http.Error(w, "método não permitido", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store, no-cache, must-revalidate")
	w.Header().Set("Pragma", "no-cache")
	w.Header().Set("Expires", "0")
	w.Write([]byte(`<!doctype html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#003629">
<title>Atualizando SaintDeni</title>
<style>
body{margin:0;min-height:100vh;display:grid;place-items:center;background:#f4f7f6;color:#17201d;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Arial,sans-serif}
main{max-width:360px;padding:26px;text-align:center;background:#fff;border:1px solid #dce4df;border-radius:18px;margin:18px}
h1{font-size:22px;margin:0 0 8px}p{font-size:13px;line-height:1.5;color:#65736d;margin:0 0 18px}
a{display:inline-block;background:#003629;color:#fff;text-decoration:none;border-radius:10px;padding:12px 16px;font-weight:700}
</style>
</head>
<body>
<main>
<h1>Atualizando o app</h1>
<p>Limpando a versão antiga e abrindo a PWA atualizada. Seus clientes, rotas e visitas salvos não serão apagados.</p>
<a id="go" href="/motorista/?v=20261212-9">Abrir app atualizado</a>
</main>
<script>
(async function(){
  try {
    if ("serviceWorker" in navigator) {
      const registrations = await navigator.serviceWorker.getRegistrations();
      await Promise.all(registrations.map(function(registration){ return registration.unregister(); }));
    }
  } catch (e) {}
  try {
    if ("caches" in window) {
      const keys = await caches.keys();
      await Promise.all(keys.map(function(key){ return caches.delete(key); }));
    }
  } catch (e) {}
  window.location.replace("/motorista/?v=20261212-9");
})();
</script>
</body>
</html>`))
}
