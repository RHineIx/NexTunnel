// NexTunnel tun2socks wrapper.
//
// Android's ProcessBuilder closes inherited file descriptors in child
// processes, so the TUN fd cannot be passed by number (fd://N dies).
// Instead this wrapper listens on a Unix socket and receives the TUN fd
// via SCM_RIGHTS (LocalSocket.setFileDescriptorsForSend on the Kotlin
// side), then starts the xjasonlyu/tun2socks engine with that fd.
package main

import (
	"flag"
	"fmt"
	"net"
	"os"
	"os/signal"
	"syscall"

	_ "github.com/xjasonlyu/tun2socks/v2/dns"
	"github.com/xjasonlyu/tun2socks/v2/engine"
	"golang.org/x/sys/unix"
)

func main() {
	proxy := flag.String("proxy", "", "proxy URL, e.g. socks5://127.0.0.1:10808")
	mtu := flag.Int("mtu", 1500, "TUN MTU")
	sockPath := flag.String("sock", "", "unix socket path to receive the TUN fd on")
	flag.Parse()
	if *proxy == "" || *sockPath == "" {
		fmt.Fprintln(os.Stderr, "usage: nextun2socks --proxy socks5://127.0.0.1:10808 --sock <path> [--mtu 1500]")
		os.Exit(2)
	}

	_ = os.Remove(*sockPath)
	ln, err := net.Listen("unix", *sockPath)
	if err != nil {
		fmt.Fprintln(os.Stderr, "listen unix:", err)
		os.Exit(1)
	}
	fmt.Println("tun2socks wrapper waiting for TUN fd on", *sockPath)
	conn, err := ln.Accept()
	if err != nil {
		fmt.Fprintln(os.Stderr, "accept:", err)
		os.Exit(1)
	}
	uc, ok := conn.(*net.UnixConn)
	if !ok {
		fmt.Fprintln(os.Stderr, "not a unix conn")
		os.Exit(1)
	}
	raw, err := uc.SyscallConn()
	if err != nil {
		fmt.Fprintln(os.Stderr, "syscall conn:", err)
		os.Exit(1)
	}
	var tunFd = -1
	var recvErr error
	ctrlErr := raw.Control(func(fd uintptr) {
		buf := make([]byte, 1)
		oob := make([]byte, unix.CmsgSpace(4))
		_, oobn, _, _, err := unix.Recvmsg(int(fd), buf, oob, 0)
		if err != nil {
			recvErr = err
			return
		}
		msgs, err := unix.ParseSocketControlMessage(oob[:oobn])
		if err != nil {
			recvErr = err
			return
		}
		for _, m := range msgs {
			fds, err := unix.ParseUnixRights(&m)
			if err == nil && len(fds) > 0 {
				tunFd = fds[0]
			}
		}
	})
	if ctrlErr != nil || recvErr != nil || tunFd < 0 {
		fmt.Fprintf(os.Stderr, "receive fd failed: ctrl=%v recv=%v fd=%d\n", ctrlErr, recvErr, tunFd)
		os.Exit(1)
	}
	fmt.Println("tun2socks received TUN fd", tunFd)
	_ = conn.Close()
	_ = ln.Close()
	_ = os.Remove(*sockPath)

	engine.Insert(&engine.Key{
		MTU:      *mtu,
		Proxy:    *proxy,
		Device:   fmt.Sprintf("fd://%d", tunFd),
		LogLevel: "error",
		TCPSendBufferSize:    "1m",
		TCPReceiveBufferSize: "1m",
		TCPModerateReceiveBuffer: true,
	})
	engine.Start()
	defer engine.Stop()
	fmt.Println("tun2socks engine started")

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	<-sigCh
}
