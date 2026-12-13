package hev.htproxy

/**
 * JNI bridge to hev-socks5-tunnel (native libhev-socks5-tunnel.so).
 * The native side registers these methods on this exact class name
 * (hev/htproxy/TProxyService), so do not rename/move this class.
 */
class TProxyService {
    external fun TProxyStartService(configPath: String, fd: Int): Boolean
    external fun TProxyStopService(): Boolean
    external fun TProxyIsRunning(): Boolean
    external fun TProxyGetStats(): LongArray

    companion object {
        init {
            System.loadLibrary("hev-socks5-tunnel")
        }
    }
}
