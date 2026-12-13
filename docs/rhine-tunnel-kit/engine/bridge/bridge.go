// Package bridge exposes a small gomobile API for an Android application.
// The Android VPN service and TUN-to-SOCKS adapter are separate components.
package bridge

import (
	"encoding/json"
	"errors"
	"strings"
	"sync"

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

var (
	mu     sync.Mutex
	server *core.Instance
)

// Start launches the local SOCKS listener and the selected outbound.
// Call on a background thread; the supplied JSON must use a localhost inbound.
func Start(configJSON string) error {
	mu.Lock()
	defer mu.Unlock()
	if server != nil {
		return nil
	}
	var bounds struct {
		Inbounds []struct {
			Listen string `json:"listen"`
		} `json:"inbounds"`
	}
	if err := json.Unmarshal([]byte(configJSON), &bounds); err != nil {
		return err
	}
	if len(bounds.Inbounds) == 0 {
		return errors.New("a localhost inbound is required")
	}
	for _, inbound := range bounds.Inbounds {
		if inbound.Listen != "127.0.0.1" && inbound.Listen != "::1" {
			return errors.New("inbounds must listen on localhost only")
		}
	}
	config, err := core.LoadConfig("json", strings.NewReader(configJSON))
	if err != nil {
		return err
	}
	instance, err := core.New(config)
	if err != nil {
		return err
	}
	if err := instance.Start(); err != nil {
		instance.Close()
		return err
	}
	server = instance
	return nil
}

// Stop closes the engine and its listener.
func Stop() error {
	mu.Lock()
	defer mu.Unlock()
	if server == nil {
		return nil
	}
	instance := server
	server = nil
	return instance.Close()
}
