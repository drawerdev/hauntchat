package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

@TargetApi(16)
public final class Api16Tls12SocketFactory extends SSLSocketFactory {
    private static final String PROTOCOL_TLS_V1_2 = "TLSv1.2";

    private final SSLSocketFactory delegate;

    private Api16Tls12SocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    public static Api16Tls12SocketFactory create(X509TrustManager trustManager)
            throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext sslContext;
        try {
            sslContext = SSLContext.getInstance(PROTOCOL_TLS_V1_2);
        } catch (NoSuchAlgorithmException e) {
            sslContext = SSLContext.getInstance("TLS");
        }
        TrustManager[] trustManagers = trustManager != null ? new TrustManager[]{trustManager} : null;
        sslContext.init(null, trustManagers, null);
        return new Api16Tls12SocketFactory(sslContext.getSocketFactory());
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket() throws IOException {
        return patch(delegate.createSocket(), null);
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose), host);
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), host);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return patch(delegate.createSocket(host, port, localHost, localPort), host);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), null);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
            throws IOException {
        return patch(delegate.createSocket(address, port, localAddress, localPort), null);
    }

    private static Socket patch(Socket socket, String host) {
        if (socket instanceof SSLSocket) {
            SSLSocket sslSocket = (SSLSocket) socket;
            String[] supported = sslSocket.getSupportedProtocols();
            if (containsProtocol(supported, PROTOCOL_TLS_V1_2)) {
                sslSocket.setEnabledProtocols(new String[]{PROTOCOL_TLS_V1_2});
            }
            if (host != null && host.length() > 0) {
                setSniHostname(sslSocket, host);
            }
        }
        return socket;
    }

    private static boolean containsProtocol(String[] protocols, String target) {
        if (protocols == null) {
            return false;
        }
        for (int i = 0; i < protocols.length; i++) {
            if (target.equals(protocols[i])) {
                return true;
            }
        }
        return false;
    }

    private static void setSniHostname(SSLSocket socket, String host) {
        try {
            Method setHostname = socket.getClass().getMethod("setHostname", String.class);
            setHostname.invoke(socket, host);
        } catch (Throwable ignored) {
            // Not all SSLSocket implementations expose setHostname(String)
        }
    }
}
