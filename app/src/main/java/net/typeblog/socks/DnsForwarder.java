package net.typeblog.socks;

import android.net.VpnService;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Local DNS forwarder.
 *
 * tun2socks redirects DNS queries to 26.26.26.1:8091, where this
 * forwarder listens. Each query is sent to the configured DNS server
 * over TCP through the SOCKS5 proxy itself, so name resolution works
 * even when direct DNS traffic from the phone is blocked or poisoned
 * (the old pdnsd setup queried the upstream DNS server directly,
 * bypassing the proxy, which left most overseas apps unable to
 * resolve any domain).
 */
class DnsForwarder {
    private static final String TAG = DnsForwarder.class.getSimpleName();
    private static final int LISTEN_PORT = 8091;
    private static final int TIMEOUT_MS = 6000;

    private final VpnService mVpnService;
    private final String mProxyServer;
    private final int mProxyPort;
    private final String mUsername;
    private final String mPassword;
    private final String mDnsServer;
    private final int mDnsPort;

    private volatile boolean mRunning = false;
    private DatagramSocket mSocket;
    private Thread mThread;

    DnsForwarder(VpnService vpnService, String proxyServer, int proxyPort,
                 String username, String password, String dnsServer, int dnsPort) {
        mVpnService = vpnService;
        mProxyServer = proxyServer;
        mProxyPort = proxyPort;
        mUsername = username;
        mPassword = password;
        mDnsServer = dnsServer;
        mDnsPort = dnsPort;
    }

    synchronized void start() {
        if (mRunning) {
            return;
        }
        mRunning = true;
        mThread = new Thread(this::listenLoop, "dns-forwarder");
        mThread.setDaemon(true);
        mThread.start();
    }

    synchronized void stop() {
        mRunning = false;
        if (mSocket != null) {
            mSocket.close();
            mSocket = null;
        }
        if (mThread != null) {
            mThread.interrupt();
            mThread = null;
        }
    }

    private void listenLoop() {
        try {
            mSocket = new DatagramSocket(LISTEN_PORT);
            byte[] buffer = new byte[4096];
            while (mRunning) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                mSocket.receive(packet);
                byte[] query = Arrays.copyOf(packet.getData(), packet.getLength());
                InetAddress fromAddress = packet.getAddress();
                int fromPort = packet.getPort();
                Thread worker = new Thread(() -> handleQuery(query, fromAddress, fromPort),
                        "dns-query");
                worker.setDaemon(true);
                worker.start();
            }
        } catch (Exception e) {
            if (mRunning) {
                Log.w(TAG, "DNS forwarder stopped", e);
            }
        }
    }

    private void handleQuery(byte[] query, InetAddress fromAddress, int fromPort) {
        try {
            byte[] response = queryViaProxy(query);
            if (response == null || mSocket == null || mSocket.isClosed()) {
                return;
            }
            mSocket.send(new DatagramPacket(response, response.length, fromAddress, fromPort));
        } catch (Exception e) {
            Log.w(TAG, "DNS query failed", e);
        }
    }

    private byte[] queryViaProxy(byte[] query) throws Exception {
        Socket socket = new Socket();
        try {
            // Keep the proxy connection itself out of the VPN tunnel.
            mVpnService.protect(socket);
            socket.connect(new InetSocketAddress(mProxyServer, mProxyPort), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            boolean useAuth = mUsername != null && !mUsername.isEmpty();
            if (useAuth) {
                out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
            } else {
                out.write(new byte[]{0x05, 0x01, 0x00});
            }
            out.flush();

            byte[] greeting = readFully(in, 2);
            if (greeting[0] != 0x05 || greeting[1] == (byte) 0xFF) {
                throw new Exception("SOCKS5 greeting rejected");
            }
            if (greeting[1] == 0x02) {
                byte[] user = mUsername.getBytes(StandardCharsets.UTF_8);
                byte[] pass = (mPassword == null ? "" : mPassword)
                        .getBytes(StandardCharsets.UTF_8);
                ByteArrayOutputStream auth = new ByteArrayOutputStream();
                auth.write(0x01);
                auth.write(user.length);
                auth.write(user);
                auth.write(pass.length);
                auth.write(pass);
                out.write(auth.toByteArray());
                out.flush();
                byte[] authReply = readFully(in, 2);
                if (authReply[1] != 0x00) {
                    throw new Exception("SOCKS5 authentication failed");
                }
            }

            byte[] dnsIp = InetAddress.getByName(mDnsServer).getAddress();
            ByteArrayOutputStream request = new ByteArrayOutputStream();
            request.write(0x05);
            request.write(0x01);
            request.write(0x00);
            if (dnsIp.length == 4) {
                request.write(0x01);
            } else {
                request.write(0x04);
            }
            request.write(dnsIp);
            request.write((mDnsPort >> 8) & 0xFF);
            request.write(mDnsPort & 0xFF);
            out.write(request.toByteArray());
            out.flush();

            byte[] replyHead = readFully(in, 4);
            if (replyHead[1] != 0x00) {
                throw new Exception("SOCKS5 connect failed: " + replyHead[1]);
            }
            int boundLength;
            switch (replyHead[3]) {
                case 0x01:
                    boundLength = 4;
                    break;
                case 0x04:
                    boundLength = 16;
                    break;
                case 0x03:
                    boundLength = readFully(in, 1)[0] & 0xFF;
                    break;
                default:
                    throw new Exception("Unknown SOCKS5 address type");
            }
            readFully(in, boundLength + 2);

            // DNS over TCP: two-byte length prefix, then the message.
            out.write((query.length >> 8) & 0xFF);
            out.write(query.length & 0xFF);
            out.write(query);
            out.flush();

            byte[] lengthBytes = readFully(in, 2);
            int length = ((lengthBytes[0] & 0xFF) << 8) | (lengthBytes[1] & 0xFF);
            if (length <= 0 || length > 65535) {
                throw new Exception("Invalid DNS response length");
            }
            return readFully(in, length);
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static byte[] readFully(InputStream in, int length) throws Exception {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(data, offset, length - offset);
            if (read < 0) {
                throw new Exception("Unexpected end of stream");
            }
            offset += read;
        }
        return data;
    }
}
