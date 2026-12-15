// NexTunnel SSH engine: local SOCKS5 server forwarding through an SSH
// connection, with optional HTTP payload injection or TLS/SNI wrapping
// before the SSH handshake (DarkTunnel-style inject modes).
package main

import (
	"bufio"
	"crypto/tls"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
)

type Config struct {
	Server     string `json:"server"`
	Port       int    `json:"port"`
	Username   string `json:"username"`
	Password   string `json:"password"`
	PrivateKey string `json:"privateKey"`
	Mode       string `json:"mode"` // direct | payload | sni | payload_sni
	Payload    string `json:"payload"`
	SNI        string `json:"sni"`
	ProxyHost  string `json:"proxyHost"`
	ProxyPort  int    `json:"proxyPort"`
	Listen     string `json:"listen"` // SOCKS5 listen address
	BufferSize int    `json:"bufferSize"`
	InjectPort int    `json:"injectPort"` // dial this port instead of Port when injecting
}

var cfg Config
var client *ssh.Client
var clientMu sync.Mutex

func main() {
	if len(os.Args) < 2 {
		fail(fmt.Errorf("usage: nexssh <config.json>"))
	}
	// "-" reads the config from stdin, so credentials never touch disk.
	var data []byte
	var err error
	if os.Args[1] == "-" {
		data, err = io.ReadAll(os.Stdin)
	} else {
		data, err = os.ReadFile(os.Args[1])
	}
	if err != nil {
		fail(err)
	}
	if err := json.Unmarshal(data, &cfg); err != nil {
		fail(err)
	}
	if cfg.Listen == "" {
		cfg.Listen = "127.0.0.1:10808"
	}
	if _, err := sshClient(); err != nil {
		fail(fmt.Errorf("ssh connect: %w", err))
	}
	ln, err := net.Listen("tcp", cfg.Listen)
	if err != nil {
		fail(err)
	}
	fmt.Println("NexTunnel SSH core started, SOCKS5 on", cfg.Listen)
	for {
		conn, err := ln.Accept()
		if err != nil {
			continue
		}
		go handleSocks(conn)
	}
}

// bufferedConn replays bytes the inject response reader buffered.
type bufferedConn struct {
	net.Conn
	r io.Reader
}

func (c *bufferedConn) Read(b []byte) (int, error) { return c.r.Read(b) }

func dialRaw() (net.Conn, error) {
	dialPort := cfg.Port
	if cfg.InjectPort > 0 {
		dialPort = cfg.InjectPort
	}
	target := net.JoinHostPort(cfg.Server, strconv.Itoa(dialPort))
	d := net.Dialer{Timeout: 20 * time.Second}
	var conn net.Conn
	var err error
	if cfg.ProxyHost != "" && cfg.ProxyPort > 0 {
		// HTTP CONNECT proxy (inject via proxy)
		conn, err = d.Dial("tcp", net.JoinHostPort(cfg.ProxyHost, strconv.Itoa(cfg.ProxyPort)))
		if err != nil {
			return nil, err
		}
		payload := expandPayload(cfg.Payload, target)
		if payload == "" {
			payload = "CONNECT " + target + " HTTP/1.1\r\nHost: " + target + "\r\n\r\n"
		}
		if _, err := io.WriteString(conn, payload); err != nil {
			conn.Close()
			return nil, err
		}
		if bc, err := readHTTPResponse(conn); err != nil {
			conn.Close()
			return nil, err
		} else {
			conn = bc
		}
	} else {
		conn, err = d.Dial("tcp", target)
		if err != nil {
			return nil, err
		}
		if cfg.Mode == "payload" || cfg.Mode == "payload_sni" {
			payload := expandPayload(cfg.Payload, target)
			if payload != "" {
				if _, err := io.WriteString(conn, payload); err != nil {
					conn.Close()
					return nil, err
				}
				// Best effort: consume an HTTP response if one comes.
				conn.SetReadDeadline(time.Now().Add(3 * time.Second))
				if bc, err := readHTTPResponse(conn); err == nil {
					conn = bc
				}
				conn.SetReadDeadline(time.Time{})
			}
		}
	}
	if cfg.Mode == "sni" || cfg.Mode == "payload_sni" {
		sni := cfg.SNI
		if sni == "" {
			sni = cfg.Server
		}
		tconn := tls.Client(conn, &tls.Config{ServerName: sni, InsecureSkipVerify: true})
		if err := tconn.Handshake(); err != nil {
			conn.Close()
			return nil, fmt.Errorf("tls/sni handshake: %w", err)
		}
		conn = tconn
	}
	return conn, nil
}

func expandPayload(p, target string) string {
	if p == "" {
		return ""
	}
	host := cfg.Server
	r := strings.NewReplacer(
		"[host]", host,
		"[port]", strconv.Itoa(cfg.Port),
		"[host_port]", target,
		"[crlf]", "\r\n",
		"[cr]", "\r",
		"[lf]", "\n",
		"[ua]", "Mozilla/5.0",
	)
	return r.Replace(p)
}

func readHTTPResponse(conn net.Conn) (net.Conn, error) {
	br := bufio.NewReader(conn)
	status, err := br.ReadString('\n')
	if err != nil {
		return nil, err
	}
	if !strings.Contains(status, "200") && !strings.Contains(status, "101") {
		// Some inject servers answer with other codes then pass through;
		// only treat a missing HTTP marker as fatal.
		if !strings.HasPrefix(status, "HTTP/") {
			return nil, fmt.Errorf("unexpected inject response: %s", strings.TrimSpace(status))
		}
	}
	for {
		line, err := br.ReadString('\n')
		if err != nil {
			return nil, err
		}
		if line == "\r\n" || line == "\n" {
			break
		}
	}
	if br.Buffered() > 0 {
		return &bufferedConn{Conn: conn, r: io.MultiReader(br, conn)}, nil
	}
	return conn, nil
}

func sshClient() (*ssh.Client, error) {
	clientMu.Lock()
	defer clientMu.Unlock()
	if client != nil {
		if _, _, err := client.SendRequest("keepalive@nextunnel", true, nil); err == nil {
			return client, nil
		}
		client.Close()
		client = nil
	}
	auth := []ssh.AuthMethod{}
	if cfg.Password != "" {
		auth = append(auth, ssh.Password(cfg.Password))
	}
	if cfg.PrivateKey != "" {
		signer, err := ssh.ParsePrivateKey([]byte(cfg.PrivateKey))
		if err != nil {
			return nil, err
		}
		auth = append(auth, ssh.PublicKeys(signer))
	}
	raw, err := dialRaw()
	if err != nil {
		return nil, err
	}
	conf := &ssh.ClientConfig{
		User:            cfg.Username,
		Auth:            auth,
		HostKeyCallback: ssh.InsecureIgnoreHostKey(),
		Timeout:         20 * time.Second,
	}
	c, chans, reqs, err := ssh.NewClientConn(raw, net.JoinHostPort(cfg.Server, strconv.Itoa(cfg.Port)), conf)
	if err != nil {
		return nil, err
	}
	client = ssh.NewClient(c, chans, reqs)
	fmt.Println("SSH connected to", cfg.Server)
	return client, nil
}

func handleSocks(conn net.Conn) {
	defer conn.Close()
	buf := make([]byte, 512)
	if _, err := io.ReadFull(conn, buf[:2]); err != nil {
		return
	}
	nMethods := int(buf[1])
	if _, err := io.ReadFull(conn, buf[:nMethods]); err != nil {
		return
	}
	conn.Write([]byte{0x05, 0x00})
	if _, err := io.ReadFull(conn, buf[:4]); err != nil {
		return
	}
	if buf[1] != 0x01 { // only CONNECT; UDP not supported over SSH
		conn.Write([]byte{0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	var host string
	switch buf[3] {
	case 0x01:
		if _, err := io.ReadFull(conn, buf[:4]); err != nil {
			return
		}
		host = net.IP(buf[:4]).String()
	case 0x03:
		if _, err := io.ReadFull(conn, buf[:1]); err != nil {
			return
		}
		l := int(buf[0])
		if _, err := io.ReadFull(conn, buf[:l]); err != nil {
			return
		}
		host = string(buf[:l])
	case 0x04:
		if _, err := io.ReadFull(conn, buf[:16]); err != nil {
			return
		}
		host = net.IP(buf[:16]).String()
	default:
		return
	}
	if _, err := io.ReadFull(conn, buf[:2]); err != nil {
		return
	}
	port := binary.BigEndian.Uint16(buf[:2])
	cl, err := sshClient()
	if err != nil {
		conn.Write([]byte{0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	remote, err := cl.Dial("tcp", net.JoinHostPort(host, strconv.Itoa(int(port))))
	if err != nil {
		conn.Write([]byte{0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	defer remote.Close()
	conn.Write([]byte{0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
	bufSize := cfg.BufferSize
	if bufSize <= 0 {
		bufSize = 32768
	}
	done := make(chan struct{}, 2)
	go func() { io.CopyBuffer(remote, conn, make([]byte, bufSize)); done <- struct{}{} }()
	go func() { io.CopyBuffer(conn, remote, make([]byte, bufSize)); done <- struct{}{} }()
	<-done
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, err)
	os.Exit(1)
}
