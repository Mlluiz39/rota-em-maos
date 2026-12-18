package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"
)

func main() {
	syscall.Umask(0o077)
	log.SetFlags(log.LstdFlags)
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}
	switch os.Args[1] {
	case "init":
		initCommand(os.Args[2:])
	case "add-device":
		addDeviceCommand(os.Args[2:])
	case "remove-device":
		removeDeviceCommand(os.Args[2:])
	case "serve":
		serveCommand(os.Args[2:])
	case "help", "-h", "--help":
		usage()
	default:
		fmt.Fprintf(os.Stderr, "comando desconhecido: %s\n\n", os.Args[1])
		usage()
		os.Exit(2)
	}
}

func usage() {
	fmt.Fprint(os.Stderr, `SaintDeni · painel do gestor

Uso:
  painel init [--data ./data] [--name "Motorista 1"]
  painel add-device --name "Motorista 2" [--data ./data]
  painel remove-device --name "Motorista 2" [--data ./data]
  painel serve [--data ./data] [--addr 127.0.0.1:8765]

Para reaproveitar as credenciais e rotas do backend Python:
  painel serve --data ../app/backend/data
`)
}

func initCommand(args []string) {
	fs := flag.NewFlagSet("init", flag.ExitOnError)
	data := fs.String("data", "./data", "pasta de dados")
	name := fs.String("name", "Motorista 1", "nome do primeiro aparelho")
	fs.Parse(args)
	if err := os.MkdirAll(*data, 0o700); err != nil {
		log.Fatal(err)
	}
	_ = os.Chmod(*data, 0o700)
	if err := initAccess(filepath.Join(*data, "acesso.json"), *name); err != nil {
		log.Fatal(err)
	}
	fmt.Println("Credenciais criadas em", filepath.Join(*data, "acesso.json"))
	fmt.Println("Aparelho:", *name)
}

func addDeviceCommand(args []string) {
	fs := flag.NewFlagSet("add-device", flag.ExitOnError)
	data := fs.String("data", "./data", "pasta de dados")
	name := fs.String("name", "", "nome do aparelho")
	fs.Parse(args)
	if *name == "" {
		fs.Usage()
		os.Exit(2)
	}
	if err := addDevice(filepath.Join(*data, "acesso.json"), *name); err != nil {
		log.Fatal(err)
	}
	fmt.Println("Aparelho adicionado:", *name)
}

func removeDeviceCommand(args []string) {
	fs := flag.NewFlagSet("remove-device", flag.ExitOnError)
	data := fs.String("data", "./data", "pasta de dados")
	name := fs.String("name", "", "nome do aparelho")
	fs.Parse(args)
	if *name == "" {
		fs.Usage()
		os.Exit(2)
	}
	if err := removeDevice(filepath.Join(*data, "acesso.json"), *name); err != nil {
		log.Fatal(err)
	}
	fmt.Println("Acesso removido:", *name)
}

func serveCommand(args []string) {
	fs := flag.NewFlagSet("serve", flag.ExitOnError)
	data := fs.String("data", "./data", "pasta de dados")
	addr := fs.String("addr", "127.0.0.1:8765", "endereço de escuta")
	fs.Parse(args)

	keys := filepath.Join(*data, "acesso.json")
	if _, err := os.Stat(keys); err != nil {
		log.Fatalf("execute init primeiro: %v", err)
	}
	if err := os.MkdirAll(*data, 0o700); err != nil {
		log.Fatal(err)
	}
	_ = os.Chmod(*data, 0o700)
	store, err := OpenStore(filepath.Join(*data, "rotas.db"))
	if err != nil {
		log.Fatal(err)
	}
	defer store.Close()

	server := NewServer(store, newCredentials(keys))
	server.apkDir = filepath.Join(*data, "apks")
	httpServer := &http.Server{
		Addr:              *addr,
		Handler:           server.Handler(),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		IdleTimeout:       120 * time.Second,
		MaxHeaderBytes:    1 << 20,
	}

	stop, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	go server.watchAPKs(stop)
	defer cancel()
	go func() {
		<-stop.Done()
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := httpServer.Shutdown(ctx); err != nil {
			log.Printf("encerrando: %v", err)
		}
	}()

	log.Printf("painel em http://%s", *addr)
	log.Printf("dados em %s", *data)
	if err := httpServer.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
}
