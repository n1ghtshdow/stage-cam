package net.cameramod.cameramod.audio;

import net.cameramod.cameramod.CameraMod;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

final class MicrophoneStream implements AutoCloseable {
    private static final long BLOCK_TIME = TimeUnit.MILLISECONDS.toNanos(20);
    private static final int MAX_REQUEST_BYTES = 4096;
    private static final String LOOPBACK = "127.0.0.1";

    private final ServerSocketChannel server;
    private final MicrophoneMixer mixer = new MicrophoneMixer();
    private final String path = "/" + UUID.randomUUID() + "/stagecam.wav";
    private final int port;
    private final Thread worker;
    private volatile SocketChannel peer;
    private volatile boolean connected;
    private volatile boolean closed;

    MicrophoneStream(int port) throws IOException {
        this.port = port;
        server = ServerSocketChannel.open(StandardProtocolFamily.INET);
        try {
            server.bind(new InetSocketAddress(LOOPBACK, port), 1);
        } catch (IOException | RuntimeException failure) {
            server.close();
            mixer.close();
            throw failure;
        }
        worker = Thread.ofPlatform().daemon().name("StageCam audio output").start(this::serve);
    }

    String url() {
        return "http://" + LOOPBACK + ":" + port + path;
    }

    boolean isConnected() {
        return connected;
    }

    MicrophoneMixer mixer() {
        return mixer;
    }

    String statistics() {
        return "StageCam audio: loopback port " + port + ", receiver=" + (connected ? "connected" : "waiting")
            + ", 48 kHz stereo, " + mixer.statistics();
    }

    private void serve() {
        while (!closed) {
            SocketChannel accepted;
            try {
                accepted = server.accept();
            } catch (IOException failure) {
                if (!closed) CameraMod.LOGGER.warn("StageCam audio stopped accepting connections", failure);
                return;
            }
            try (accepted) {
                peer = accepted;
                if (!closed) sendWav(accepted);
            } catch (IOException failure) {
                if (!closed) CameraMod.LOGGER.debug("StageCam audio receiver disconnected", failure);
            } finally {
                connected = false;
                peer = null;
                mixer.reset();
            }
        }
    }

    private void sendWav(SocketChannel socket) throws IOException {
        socket.socket().setSoTimeout(750);
        socket.setOption(StandardSocketOptions.TCP_NODELAY, true);
        socket.setOption(StandardSocketOptions.SO_SNDBUF, MicrophoneMixer.BYTES_PER_BLOCK * 2);
        if (!readRequest(socket)) return;

        socket.configureBlocking(false);
        write(socket, StandardCharsets.US_ASCII.encode(
            "HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"));
        write(socket, waveHeader());
        connected = true;

        var block = ByteBuffer.allocate(MicrophoneMixer.BYTES_PER_BLOCK).order(ByteOrder.LITTLE_ENDIAN);
        long next = System.nanoTime();
        while (!closed) {
            mixer.render(block);
            if (closed) return;
            write(socket, block);
            next += BLOCK_TIME;
            long remaining = next - System.nanoTime();
            while (remaining > 0 && !closed) {
                LockSupport.parkNanos(remaining);
                remaining = next - System.nanoTime();
            }
            if (remaining < -BLOCK_TIME) next = System.nanoTime();
        }
    }

    private boolean readRequest(SocketChannel socket) throws IOException {
        var input = new BufferedInputStream(socket.socket().getInputStream());
        var requestLine = new StringBuilder();
        int tail = 0;
        boolean firstLine = true;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        for (int i = 0; i < MAX_REQUEST_BYTES && System.nanoTime() < deadline; i++) {
            int next = input.read();
            if (next < 0) return false;
            if (firstLine) {
                if (next == '\r') {
                    firstLine = false;
                } else {
                    requestLine.append((char) next);
                }
            }
            tail = (tail << 8) | next;
            if (tail == 0x0d0a0d0a) {
                String request = requestLine.toString();
                return request.equals("GET " + path + " HTTP/1.1") || request.equals("GET " + path + " HTTP/1.0");
            }
        }
        return false;
    }

    private static ByteBuffer waveHeader() {
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{'R','I','F','F'}).putInt(-1).put(new byte[]{'W','A','V','E'});
        header.put(new byte[]{'f','m','t',' '}).putInt(16).putShort((short) 1).putShort((short) 2);
        header.putInt(MicrophoneMixer.RATE).putInt(MicrophoneMixer.RATE * 4).putShort((short) 4).putShort((short) 16);
        header.put(new byte[]{'d','a','t','a'}).putInt(-1);
        return header.flip();
    }

    private void write(SocketChannel socket, ByteBuffer data) throws IOException {
        long deadline = System.nanoTime() + BLOCK_TIME;
        while (data.hasRemaining() && !closed) {
            if (socket.write(data) != 0) continue;
            if (System.nanoTime() >= deadline) throw new IOException("Audio receiver stopped reading");
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
    }

    @Override
    public void close() {
        closed = true;
        connected = false;
        worker.interrupt();
        mixer.close();
        try {
            server.close();
        } catch (IOException failure) {
            CameraMod.LOGGER.debug("Could not close the StageCam audio listener", failure);
        }
        var socket = peer;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException failure) {
                CameraMod.LOGGER.debug("Could not close the StageCam audio receiver", failure);
            }
        }
    }
}
