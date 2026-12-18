// NexTunnel SSH engine: local SOCKS5 server forwarding through an SSH
// connection, with optional HTTP payload injection or TLS/SNI wrapping
// before the SSH handshake (DarkTunnel-style inject modes).
package main

import (
	"bufio"
	"crypto/sha256"
	"crypto/subtle"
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
	// Session credentials for the local SOCKS5 inbound. Empty user =
	// no-auth (backward compatibility with older app versions).
	SocksUser string `json:"socksUser"`
	SocksPass string `json:"socksPass"`
	// Optional pinned host key fingerprint ("SHA256:..." as printed by
	// ssh-keygen -lf). When set, the server key must match exactly.
	HostKeyFingerprint string `json:"hostKeyFingerprint"`
	// Path (app filesDir) for TOFU known-hosts storage. Used when no
	// fingerprint is pinned.
	KnownHostsFile string `json:"knownHostsFile"`
}

const (
	maxBufferSize  = 256 * 1024
	maxConnections = 256
)

var cfg Config
var client *ssh.Client
var clientMu sync.Mutex
var knownHostsMu sync.Mutex
var connSem = make(chan struct{}, maxConnections)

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
	if cfg.BufferSize > maxBufferSize {
		cfg.BufferSize = maxBufferSize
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
		select {
		case connSem <- struct{}{}:
			go func() {
				defer func() { <-connSem }()
				handleSocks(conn)
			}()
		default:
			// At capacity: refuse rather than queue unboundedly.
			conn.Close()
		}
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

// normalizeFingerprint accepts a pinned fingerprint with or without the
// "SHA256:" prefix and returns the canonical ssh.FingerprintSHA256 form.
func normalizeFingerprint(fp string) string {
	fp = strings.TrimSpace(fp)
	if fp == "" {
		return ""
	}
	if !strings.HasPrefix(fp, "SHA256:") {
		fp = "SHA256:" + fp
	}
	return strings.TrimRight(fp, "=")
}

// hostKeyCallback verifies the server host key: exact match against a
// pinned fingerprint if configured, otherwise trust-on-first-use against
// the known-hosts file. Only when neither is configured does it accept
// any key (legacy behavior), with a loud warning.
func hostKeyCallback() ssh.HostKeyCallback {
	return func(hostname string, remote net.Addr, key ssh.PublicKey) error {
		got := strings.TrimRight(ssh.FingerprintSHA256(key), "=")
		if pinned := normalizeFingerprint(cfg.HostKeyFingerprint); pinned != "" {
			if subtle.ConstantTimeCompare([]byte(pinned), []byte(got)) != 1 {
				return fmt.Errorf("host key fingerprint mismatch for %s: got %s, pinned %s", hostname, got, pinned)
			}
			return nil
		}
		if cfg.KnownHostsFile == "" {
			fmt.Fprintln(os.Stderr, "WARNING: no host key verification configured; accepting any SSH host key for", hostname)
			return nil
		}
		knownHostsMu.Lock()
		defer knownHostsMu.Unlock()
		if data, err := os.ReadFile(cfg.KnownHostsFile); err == nil {
			for _, line := range strings.Split(string(data), "\n") {
				fields := strings.Fields(line)
				if len(fields) == 2 && fields[0] == hostname {
					if normalizeFingerprint(fields[1]) == got {
						return nil
					}
					return fmt.Errorf("host key changed for %s: stored %s, got %s (possible MITM; delete the entry from %s if the server key legitimately changed)",
						hostname, normalizeFingerprint(fields[1]), got, cfg.KnownHostsFile)
				}
			}
		}
		// First use: record and accept.
		if dir := parentDir(cfg.KnownHostsFile); dir != "" {
			os.MkdirAll(dir, 0o700)
		}
		f, err := os.OpenFile(cfg.KnownHostsFile, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o600)
		if err != nil {
			return fmt.Errorf("cannot store host key: %w", err)
		}
		defer f.Close()
		if _, err := fmt.Fprintf(f, "%s %s\n", hostname, got); err != nil {
			return fmt.Errorf("cannot store host key: %w", err)
		}
		fmt.Println("SSH host key trusted on first use for", hostname, got)
		return nil
	}
}

func parentDir(path string) string {
	if i := strings.LastIndex(path, "/"); i > 0 {
		return path[:i]
	}
	return ""
}

// probeClient sends a keepalive with a deadline. SendRequest itself has
// no timeout, so it runs in a goroutine; on timeout the caller closes the
// client, which unblocks it.
func probeClient(c *ssh.Client) bool {
	done := make(chan error, 1)
	go func() {
		_, _, err := c.SendRequest("keepalive@nextunnel", true, nil)
		done <- err
	}()
	select {
	case err := <-done:
		return err == nil
	case <-time.After(5 * time.Second):
		return false
	}
}

func sshClient() (*ssh.Client, error) {
	// Probe the existing client WITHOUT holding clientMu, so a hung
	// connection cannot block every new SOCKS request behind the mutex.
	clientMu.Lock()
	existing := client
	clientMu.Unlock()
	if existing != nil {
		if probeClient(existing) {
			clientMu.Lock()
			current := client
			clientMu.Unlock()
			if current != nil {
				return current, nil
			}
			// Another goroutine cleared it meanwhile; fall through
			// to create a fresh one under the lock below.
		} else {
			clientMu.Lock()
			if client == existing {
				client.Close()
				client = nil
			}
			clientMu.Unlock()
		}
	}
	clientMu.Lock()
	defer clientMu.Unlock()
	if client != nil {
		return client, nil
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
		HostKeyCallback: hostKeyCallback(),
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

// socksAuth runs the SOCKS5 greeting and, when session credentials are
// configured, username/password authentication (RFC 1929). Returns false
// if the connection must be dropped.
func socksAuth(conn net.Conn) bool {
	buf := make([]byte, 512)
	if _, err := io.ReadFull(conn, buf[:2]); err != nil {
		return false
	}
	if buf[0] != 0x05 {
		return false
	}
	nMethods := int(buf[1])
	if nMethods == 0 || nMethods > len(buf) {
		return false
	}
	if _, err := io.ReadFull(conn, buf[:nMethods]); err != nil {
		return false
	}
	methods := buf[:nMethods]
	if cfg.SocksUser == "" {
		// Legacy no-auth mode.
		for _, m := range methods {
			if m == 0x00 {
				conn.Write([]byte{0x05, 0x00})
				return true
			}
		}
		conn.Write([]byte{0x05, 0xFF})
		return false
	}
	offered := false
	for _, m := range methods {
		if m == 0x02 {
			offered = true
		}
	}
	if !offered {
		conn.Write([]byte{0x05, 0xFF})
		return false
	}
	conn.Write([]byte{0x05, 0x02})
	// RFC 1929: VER(1) ULEN(1) UNAME PLEN(1) PASSWD
	if _, err := io.ReadFull(conn, buf[:2]); err != nil {
		return false
	}
	if buf[0] != 0x01 {
		return false
	}
	ulen := int(buf[1])
	if _, err := io.ReadFull(conn, buf[:ulen]); err != nil {
		return false
	}
	user := string(buf[:ulen])
	if _, err := io.ReadFull(conn, buf[:1]); err != nil {
		return false
	}
	plen := int(buf[0])
	if _, err := io.ReadFull(conn, buf[:plen]); err != nil {
		return false
	}
	pass := string(buf[:plen])
	// Compare hashes so length differences do not short-circuit.
	gotUser := sha256.Sum256([]byte(user))
	wantUser := sha256.Sum256([]byte(cfg.SocksUser))
	gotPass := sha256.Sum256([]byte(pass))
	wantPass := sha256.Sum256([]byte(cfg.SocksPass))
	ok := subtle.ConstantTimeCompare(gotUser[:], wantUser[:]) &
		subtle.ConstantTimeCompare(gotPass[:], wantPass[:])
	if ok != 1 {
		conn.Write([]byte{0x01, 0x01})
		return false
	}
	conn.Write([]byte{0x01, 0x00})
	return true
}

func handleSocks(conn net.Conn) {
	defer conn.Close()
	// Deadline for greeting/auth/request so idle or slow-loris local
	// connections cannot hold a slot forever; cleared before relaying.
	conn.SetDeadline(time.Now().Add(15 * time.Second))
	if !socksAuth(conn) {
		return
	}
	buf := make([]byte, 512)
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
	conn.SetDeadline(time.Time{})
	bufSize := cfg.BufferSize
	if bufSize <= 0 {
		bufSize = 32768
	}
	if bufSize > maxBufferSize {
		bufSize = maxBufferSize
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
