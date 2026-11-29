package chartercurrency.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The Votifier socket (reviews 2026-11-29: a slow or flooding sender must never hold the server). One thread accepts;
 * each open connection gets its own virtual thread, so none waits behind another. Each has one deadline for the whole
 * exchange, counted from accept ({@link #DEADLINE_MS}); at most {@link #MAX_IN_FLIGHT} are open at once and at most
 * {@link #MAX_PER_IP} from one address, and anything over is closed at once. An accept error waits a moment before
 * the next try, so a broken socket never spins a core.
 */
public final class VoteListener {

    public static final int DEADLINE_MS = 2000;
    public static final int MAX_IN_FLIGHT = 16;
    public static final int MAX_PER_IP = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    public final String host;
    public final int port;
    private final PrivateKey key;
    private volatile Map<String, String> tokens;
    private final Consumer<VoteProtocol.Vote> sink;
    private final Consumer<String> warn;
    private final ServerSocket socket;
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("chartercurrency-votifier-", 0).factory());
    private final AtomicInteger inFlight = new AtomicInteger();
    /** Open connections by address; changed only inside {@code compute}, so a count is never lost. */
    private final Map<InetAddress, Integer> perIp = new ConcurrentHashMap<>();
    /** For tests: connections closed because a cap or the queue was full. */
    public final AtomicInteger refused = new AtomicInteger();

    public VoteListener(String host, int port, PrivateKey key, Map<String, String> tokens,
                        Consumer<VoteProtocol.Vote> sink, Consumer<String> warn) throws IOException {
        this.host = host;
        this.key = key;
        this.tokens = tokens;
        this.sink = sink;
        this.warn = warn;
        this.socket = new ServerSocket();
        socket.bind(new InetSocketAddress(host, port), 32);
        this.port = socket.getLocalPort();
    }

    public void tokens(Map<String, String> tokens) {
        this.tokens = tokens;
    }

    public void start() {
        Thread accept = new Thread(this::acceptLoop, "chartercurrency-votifier-accept");
        accept.setDaemon(true);
        accept.start();
    }

    private void acceptLoop() {
        while (!socket.isClosed()) {
            Socket c;
            try {
                c = socket.accept();
            } catch (IOException e) {
                if (socket.isClosed()) return;
                try {
                    Thread.sleep(200);
                } catch (InterruptedException stop) {
                    return;
                }
                continue;
            }
            long deadline = System.currentTimeMillis() + DEADLINE_MS;
            InetAddress from = c.getInetAddress();
            int open = inFlight.incrementAndGet();
            int fromHere = perIp.merge(from, 1, Integer::sum);
            if (open > MAX_IN_FLIGHT || fromHere > MAX_PER_IP) {
                release(from);
                refuse(c);
                continue;
            }
            try {
                pool.execute(() -> {
                    try {
                        handle(c, deadline);
                    } finally {
                        release(from);
                    }
                });
            } catch (RejectedExecutionException closed) {
                release(from);
                refuse(c);
            }
        }
    }

    private void release(InetAddress from) {
        inFlight.decrementAndGet();
        perIp.compute(from, (k, n) -> n == null || n <= 1 ? null : n - 1);
    }

    /** For tests: open connections from this address. */
    public int openFrom(InetAddress from) {
        return perIp.getOrDefault(from, 0);
    }

    private void refuse(Socket c) {
        refused.incrementAndGet();
        try {
            c.close();
        } catch (IOException ignored) {
            // gone anyway
        }
    }

    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // closing anyway
        }
        pool.shutdownNow();
    }

    /** One exchange, all of it inside the deadline set at accept. */
    void handle(Socket c, long deadline) {
        try (c) {
            OutputStream out = c.getOutputStream();
            InputStream in = c.getInputStream();
            String challenge = HexFormat.of().formatHex(bytes(16));
            out.write(VoteProtocol.greeting(challenge).getBytes(StandardCharsets.UTF_8));
            out.flush();
            byte[] head = read(c, in, 2, deadline);
            int first = ((head[0] & 0xff) << 8) | (head[1] & 0xff);
            VoteProtocol.Vote vote;
            if (VoteProtocol.isV2(first)) {
                byte[] len = read(c, in, 2, deadline);
                int length = ((len[0] & 0xff) << 8) | (len[1] & 0xff);
                if (length <= 0 || length > 8192) throw new IOException("v2 message of " + length + " bytes");
                byte[] body = read(c, in, length, deadline);
                try {
                    vote = VoteProtocol.parseV2(new String(body, StandardCharsets.UTF_8), tokens, challenge);
                } catch (Exception bad) {
                    out.write(VoteProtocol.error("refused").getBytes(StandardCharsets.UTF_8));
                    throw bad;
                }
                out.write(VoteProtocol.ok().getBytes(StandardCharsets.UTF_8));
                out.flush();
            } else {
                byte[] rest = read(c, in, VoteProtocol.V1_BLOCK - 2, deadline);
                byte[] block = new byte[VoteProtocol.V1_BLOCK];
                block[0] = head[0];
                block[1] = head[1];
                System.arraycopy(rest, 0, block, 2, rest.length);
                vote = VoteProtocol.parseV1(block, key);
            }
            sink.accept(vote);
        } catch (Exception e) {
            warn.accept(c.getInetAddress().getHostAddress() + ": " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()));
        }
    }

    /** Exactly {@code n} bytes, or a timeout once the connection's deadline passes. */
    private static byte[] read(Socket c, InputStream in, int n, long deadline) throws IOException {
        byte[] buf = new byte[n];
        int got = 0;
        while (got < n) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) throw new SocketTimeoutException("deadline passed");
            c.setSoTimeout((int) Math.max(1, left));
            int r = in.read(buf, got, n - got);
            if (r < 0) throw new IOException("closed early");
            got += r;
        }
        return buf;
    }

    private static byte[] bytes(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }
}
