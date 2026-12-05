package dev.distributedsystems.bulletinboard.server;

import java.io.IOException;
import java.io.Serial;
import java.io.Serializable;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;

/**
 * Socket factory for the internal peer-to-peer RMI stubs. It limits both the
 * connection attempt and the response wait, so an unresponsive peer fails
 * quickly and {@link ChatService} can record a hinted handoff instead of
 * blocking for minutes on the operating-system TCP timeouts.
 *
 * <p>The factory is serialized inside the exported storage stub, so peers need
 * this class on their runtime classpath (all server processes already have it).
 */
final class PeerTimeoutSocketFactory implements RMIClientSocketFactory, RMIServerSocketFactory, Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    private final int timeoutMs;

    PeerTimeoutSocketFactory(int timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be > 0");
        }
        this.timeoutMs = timeoutMs;
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), this.timeoutMs);
            socket.setSoTimeout(this.timeoutMs);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    @Override
    public ServerSocket createServerSocket(int port) throws IOException {
        return new ServerSocket(port);
    }
}
