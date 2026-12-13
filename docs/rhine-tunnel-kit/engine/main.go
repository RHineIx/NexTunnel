package main

import (
	"fmt"
	"os"
	"os/signal"
	"syscall"

	"github.com/xtls/xray-core/core"

	_ "github.com/xtls/xray-core/app/dispatcher"
	_ "github.com/xtls/xray-core/app/log"
	_ "github.com/xtls/xray-core/app/proxyman/inbound"
	_ "github.com/xtls/xray-core/app/proxyman/outbound"
	_ "github.com/xtls/xray-core/main/json"
	_ "github.com/xtls/xray-core/proxy/socks"
	_ "github.com/xtls/xray-core/proxy/vless/outbound"
	_ "github.com/xtls/xray-core/proxy/vmess/outbound"
	_ "github.com/xtls/xray-core/transport/internet/tcp"
	_ "github.com/xtls/xray-core/transport/internet/udp"
)

func main() {
	if len(os.Args) < 2 || len(os.Args) > 3 {
		fail(fmt.Errorf("usage: rhine-engine <config.json> [--check]"))
	}
	configFile, err := os.Open(os.Args[1])
	if err != nil {
		fail(err)
	}
	defer configFile.Close()
	config, err := core.LoadConfig("json", configFile)
	if err != nil {
		fail(err)
	}
	server, err := core.New(config)
	if err != nil {
		fail(err)
	}
	defer server.Close()
	if len(os.Args) == 3 && os.Args[2] == "--check" {
		fmt.Println("Configuration OK")
		return
	}
	if err := server.Start(); err != nil {
		fail(err)
	}
	signals := make(chan os.Signal, 1)
	signal.Notify(signals, os.Interrupt, syscall.SIGTERM)
	<-signals
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, err)
	os.Exit(1)
}
