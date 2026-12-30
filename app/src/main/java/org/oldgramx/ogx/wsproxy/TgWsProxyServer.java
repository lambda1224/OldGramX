/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.thunderdog.challegram.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLEncoder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Embedded local MTProto-to-WebSocket proxy server modeled after Flowseal/tg-ws-proxy.
 * Listens on 127.0.0.1, decrypts local MTProto obfuscated2 handshakes from TDLib,
 * extracts the target Telegram DC, and relays traffic over Telegram's WSS endpoints
 * (with optional domain fronting, Cloudflare worker/proxy fallback, and direct TCP fallback).
 */
public final class TgWsProxyServer {
  private static final String WS_PATH = "/apiws";
  private static final String WS_PATH_TEST = "/apiws_test";
  private static final String FRONTING_SNI = "sprinthost.ru";

  private static final int POOL_SIZE_PER_KEY = 2;
  private static final long WS_POOL_MAX_AGE_MS = 120_000L;
  private static final long TCP_BACKOFF_INITIAL_MS = 30_000L;
  private static final long TCP_BACKOFF_MAX_MS = 3_600_000L;
  private static final long WORKER_COOLDOWN_MS = 60_000L;

  public static final Map<Integer, String> DC_DEFAULT_IPS;
  public static final Map<Integer, String> DC_TEST_IPS;

  static {
    Map<Integer, String> prod = new HashMap<>();
    prod.put(1, "149.154.175.50");
    prod.put(2, "149.154.167.51");
    prod.put(3, "149.154.175.100");
    prod.put(4, "149.154.167.91");
    prod.put(5, "149.154.171.5");
    prod.put(203, "91.105.192.100");
    DC_DEFAULT_IPS = Collections.unmodifiableMap(prod);

    Map<Integer, String> test = new HashMap<>();
    test.put(1, "149.154.175.10");
    test.put(2, "149.154.167.40");
    test.put(3, "149.154.175.117");
    DC_TEST_IPS = Collections.unmodifiableMap(test);
  }

  public static final class Config {
    public final byte[] secret;
    public final Map<Integer, String> dcRedirects;
    public final boolean cfProxyFallback;
    public final List<String> cfUserDomains;
    public final List<String> cfWorkerDomains;
    public final boolean cfUseTls;
    public final boolean tcpFallback;

    public Config (
      @NonNull byte[] secret,
      @NonNull Map<Integer, String> dcRedirects,
      boolean cfProxyFallback,
      @NonNull List<String> cfUserDomains,
      @NonNull List<String> cfWorkerDomains,
      boolean cfUseTls,
      boolean tcpFallback
    ) {
      this.secret = secret;
      this.dcRedirects = Collections.unmodifiableMap(new HashMap<>(dcRedirects));
      this.cfProxyFallback = cfProxyFallback;
      this.cfUserDomains = Collections.unmodifiableList(new ArrayList<>(cfUserDomains));
      this.cfWorkerDomains = Collections.unmodifiableList(new ArrayList<>(cfWorkerDomains));
      this.cfUseTls = cfUseTls;
      this.tcpFallback = tcpFallback;
    }
  }

  public static final class Stats {
    public final AtomicInteger activeConnections = new AtomicInteger();
    public final AtomicLong wsConnections = new AtomicLong();
    public final AtomicLong cfConnections = new AtomicLong();
    public final AtomicLong tcpConnections = new AtomicLong();
    public final AtomicLong failedConnections = new AtomicLong();
    public final AtomicLong bytesUp = new AtomicLong();
    public final AtomicLong bytesDown = new AtomicLong();

    public void reset () {
      wsConnections.set(0);
      cfConnections.set(0);
      tcpConnections.set(0);
      failedConnections.set(0);
      bytesUp.set(0);
      bytesDown.set(0);
    }
  }

  public interface Listener {
    void onStatsUpdated ();
  }

  private static final class PooledWs {
    final RawWebSocket ws;
    final long createdAtMs;

    PooledWs (RawWebSocket ws, long createdAtMs) {
      this.ws = ws;
      this.createdAtMs = createdAtMs;
    }
  }

  private final Config config;
  private final Stats stats = new Stats();
  private final CfDomainBalancer cfBalancer = new CfDomainBalancer();
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final Map<String, Deque<PooledWs>> wsPool = new ConcurrentHashMap<>();
  private final Map<String, AtomicBoolean> poolRefilling = new ConcurrentHashMap<>();
  private final Map<String, Integer> tcpFailures = new ConcurrentHashMap<>();
  private final Map<String, Long> tcpRetryAfter = new ConcurrentHashMap<>();
  private final Map<String, Long> workerCooldownUntil = new ConcurrentHashMap<>();
  private final AtomicBoolean preferFrontingFirst = new AtomicBoolean(false);
  private final AtomicBoolean workerPreferTls = new AtomicBoolean(true);

  private volatile ServerSocket serverSocket;
  // region @MadeByLLM("gpt-5", id = "proxy-client-shutdown")
  // Interrupting an executor thread does not unblock a socket read.
  private final Set<Socket> clients = new HashSet<>();
  // endregion
  private volatile int boundPort = -1;
  private volatile Listener listener;
  private ExecutorService ioExecutor;
  private ScheduledExecutorService scheduler;
  private Thread acceptThread;

  public TgWsProxyServer (@NonNull Config config, @Nullable Listener listener) {
    this.config = config;
    this.listener = listener;
  }

  public Stats getStats () {
    return stats;
  }

  public boolean isRunning () {
    return running.get() && boundPort > 0;
  }

  public int getBoundPort () {
    return boundPort;
  }

  public synchronized int start (int preferredPort) throws IOException {
    if (running.get()) {
      return boundPort;
    }
    InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
    ServerSocket ss;
    try {
      ss = new ServerSocket(preferredPort, 64, loopback);
    } catch (IOException e) {
      ss = new ServerSocket(0, 64, loopback);
    }
    serverSocket = ss;
    boundPort = ss.getLocalPort();
    running.set(true);

    ioExecutor = Executors.newCachedThreadPool(r -> {
      Thread t = new Thread(r, "TgWsProxy-IO");
      t.setDaemon(true);
      return t;
    });
    scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "TgWsProxy-Sched");
      t.setDaemon(true);
      return t;
    });

    if (!config.cfUserDomains.isEmpty()) {
      cfBalancer.updateDomains(config.cfUserDomains);
    } else if (config.cfProxyFallback) {
      scheduler.scheduleWithFixedDelay(cfBalancer::refreshFromGitHub, 0, 60, TimeUnit.MINUTES);
    }

    scheduler.scheduleWithFixedDelay(this::pruneWsPool, 15, 15, TimeUnit.SECONDS);

    // Pre-warm direct WS pool for configured DC redirects
    for (Map.Entry<Integer, String> entry : config.dcRedirects.entrySet()) {
      int dc = entry.getKey();
      String ip = entry.getValue();
      if (ip != null && !ip.isEmpty()) {
        schedulePoolRefill(dc, false, false, ip);
      }
    }

    // region @MadeByLLM("gpt-5", id = "proxy-client-shutdown")
    ServerSocket listeningSocket = ss;
    acceptThread = new Thread(() -> acceptLoop(listeningSocket), "TgWsProxy-Accept");
    // endregion
    acceptThread.setDaemon(true);
    acceptThread.start();

    Log.i("[TgWsProxy] Started local TG WS Proxy on 127.0.0.1:%d", boundPort);
    notifyListener();
    return boundPort;
  }

  public synchronized void stop () {
    if (!running.getAndSet(false)) {
      return;
    }
    boundPort = -1;
    ServerSocket ss = serverSocket;
    serverSocket = null;
    if (ss != null) {
      try {
        ss.close();
      } catch (IOException ignored) { }
    }
    // region @MadeByLLM("gpt-5", id = "proxy-client-shutdown")
    for (Socket client : clients) {
      closeQuietly(client);
    }
    clients.clear();
    // endregion
    clearWsPool();
    if (scheduler != null) {
      scheduler.shutdownNow();
      scheduler = null;
    }
    if (ioExecutor != null) {
      ioExecutor.shutdownNow();
      ioExecutor = null;
    }
    cfBalancer.reset();
    tcpFailures.clear();
    tcpRetryAfter.clear();
    workerCooldownUntil.clear();
    Log.i("[TgWsProxy] Stopped local TG WS Proxy");
    notifyListener();
  }

  // region @MadeByLLM("gpt-5", id = "proxy-client-shutdown")
  private void acceptLoop (ServerSocket listeningSocket) {
    while (!listeningSocket.isClosed()) {
      try {
        Socket client = listeningSocket.accept();
        synchronized (this) {
          if (listeningSocket != serverSocket) {
            closeQuietly(client);
            return;
          }
          clients.add(client);
          ioExecutor.execute(() -> handleClient(client));
        }
      } catch (IOException e) {
        if (!listeningSocket.isClosed()) {
          Log.w("[TgWsProxy] Accept error: %s", e.getMessage());
        }
      }
    }
  }
  // endregion

  private void handleClient (Socket clientSocket) {
    stats.activeConnections.incrementAndGet();
    try {
      notifyListener(); // @MadeByLLM("gpt-5")
      clientSocket.setTcpNoDelay(true);
      clientSocket.setSoTimeout(10_000);

      InputStream clientIn = new BufferedInputStream(clientSocket.getInputStream(), 65536);
      OutputStream clientOut = new BufferedOutputStream(clientSocket.getOutputStream(), 65536);

      byte[] handshake = readExact(clientIn, TgWsCrypto.HANDSHAKE_LEN);
      clientSocket.setSoTimeout(0);

      TgWsCrypto.HandshakeResult hs = TgWsCrypto.tryHandshake(handshake, config.secret);
      if (hs == null) {
        stats.failedConnections.incrementAndGet();
        return;
      }

      byte[] relayInit = TgWsCrypto.generateRelayInit(hs.protoTag, hs.relayDcIdx());
      TgWsCrypto.CryptoCtx ctx = TgWsCrypto.buildCryptoCtx(hs.clientDecPrekeyAndIv, config.secret, relayInit);
      TgWsCrypto.MsgSplitter splitter = new TgWsCrypto.MsgSplitter(hs.protoInt);

      // 1. Direct Telegram WebSocket (pooled or fresh) if DC redirect is configured
      String targetIp = config.dcRedirects.get(hs.dcId);
      if (targetIp != null && !targetIp.isEmpty()) {
        RawWebSocket ws = borrowFromPool(hs.dcId, hs.isMedia, hs.isTestDc, targetIp);
        boolean fromPool = ws != null;
        if (ws == null) {
          ws = connectDirectWs(targetIp, hs.dcId, hs.isMedia, hs.isTestDc);
        }
        if (ws != null) {
          boolean initSent = false;
          try {
            ws.sendBinary(relayInit);
            initSent = true;
          } catch (IOException e) {
            ws.close();
            if (fromPool) {
              ws = connectDirectWs(targetIp, hs.dcId, hs.isMedia, hs.isTestDc);
              if (ws != null) {
                try {
                  ws.sendBinary(relayInit);
                  initSent = true;
                } catch (IOException e2) {
                  ws.close();
                  ws = null;
                }
              }
            } else {
              ws = null;
            }
          }
          if (ws != null && initSent) {
            stats.wsConnections.incrementAndGet();
            notifyListener();
            try {
              bridgeWs(clientSocket, clientIn, clientOut, ws, ctx, splitter);
            } finally {
              ws.close();
            }
            return;
          }
        }
      }

      // 2. Custom Cloudflare Worker fallback
      String fallbackDst = (hs.isTestDc ? DC_TEST_IPS : DC_DEFAULT_IPS).get(hs.dcId);
      if (!config.cfWorkerDomains.isEmpty() && fallbackDst != null) {
        RawWebSocket ws = connectCfWorker(fallbackDst, hs.dcId);
        if (ws != null) {
          stats.cfConnections.incrementAndGet();
          notifyListener();
          try {
            ws.sendBinary(relayInit);
            bridgeWs(clientSocket, clientIn, clientOut, ws, ctx, null);
          } finally {
            ws.close();
          }
          return;
        }
      }

      // 3. Cloudflare proxy fallback (non-test DCs)
      if (config.cfProxyFallback && !hs.isTestDc) {
        CfDomainBalancer.ConnectResult cfRes = cfBalancer.connectForDc(hs.dcId, config.cfUseTls);
        if (cfRes != null) {
          stats.cfConnections.incrementAndGet();
          notifyListener();
          try {
            cfRes.ws.sendBinary(relayInit);
            bridgeWs(clientSocket, clientIn, clientOut, cfRes.ws, ctx, splitter);
          } finally {
            cfRes.ws.close();
          }
          return;
        }
      }

      // 4. Direct TCP fallback
      if (config.tcpFallback && fallbackDst != null) {
        Socket remote = connectTcpFallback(fallbackDst, 443, relayInit);
        if (remote != null) {
          stats.tcpConnections.incrementAndGet();
          notifyListener();
          try {
            bridgeTcp(clientSocket, clientIn, clientOut, remote, ctx);
          } finally {
            closeQuietly(remote);
          }
          return;
        }
      }

      stats.failedConnections.incrementAndGet();
    } catch (Throwable t) {
      if (running.get()) {
        Log.d("[TgWsProxy] Client session ended: %s", t.getMessage());
      }
    } finally {
      closeQuietly(clientSocket);
      // region @MadeByLLM("gpt-5", id = "proxy-client-shutdown")
      synchronized (this) {
        clients.remove(clientSocket);
      }
      // endregion
      stats.activeConnections.decrementAndGet();
      notifyListener();
    }
  }

  private static List<String> wsDomains (int dc, boolean isMedia) {
    int effectiveDc = (dc == 203) ? 2 : dc;
    List<String> domains = new ArrayList<>(2);
    if (isMedia) {
      domains.add("kws" + effectiveDc + "-1.web.telegram.org");
    }
    domains.add("kws" + effectiveDc + ".web.telegram.org");
    return domains;
  }

  @Nullable
  private RawWebSocket connectDirectWs (String targetIp, int dc, boolean isMedia, boolean isTestDc) {
    String path = isTestDc ? WS_PATH_TEST : WS_PATH;
    List<String> domains = wsDomains(dc, isMedia);
    boolean frontingFirst = preferFrontingFirst.get();
    boolean[] modes = frontingFirst ? new boolean[] {true, false} : new boolean[] {false, true};

    for (String domain : domains) {
      for (boolean fronted : modes) {
        if (!running.get()) {
          return null;
        }
        try {
          RawWebSocket ws = RawWebSocket.connect(
            targetIp,
            domain,
            path,
            fronted ? FRONTING_SNI : null,
            true,
            fronted ? 7000 : 8000
          );
          preferFrontingFirst.set(fronted);
          return ws;
        } catch (IOException ignored) { }
      }
    }
    return null;
  }

  @Nullable
  private RawWebSocket connectCfWorker (String fallbackDst, int dc) {
    try {
      String path = WS_PATH + "?dst=" + URLEncoder.encode(fallbackDst, "UTF-8") + "&dc=" + dc;
      boolean tlsFirst = workerPreferTls.get();
      boolean[] modes = config.cfUseTls
        ? new boolean[] {tlsFirst, !tlsFirst}
        : new boolean[] {false};

      List<String> shuffled = new ArrayList<>(config.cfWorkerDomains);
      Collections.shuffle(shuffled);
      long now = SystemClock.elapsedRealtime();

      for (String workerDomain : shuffled) {
        Long cooldown = workerCooldownUntil.get(workerDomain);
        if (cooldown != null && now < cooldown) {
          continue;
        }
        for (int i = 0; i < modes.length; i++) {
          boolean secure = modes[i];
          try {
            RawWebSocket ws = RawWebSocket.connect(workerDomain, workerDomain, path, null, secure, 8000);
            workerPreferTls.set(secure);
            workerCooldownUntil.remove(workerDomain);
            return ws;
          } catch (java.net.SocketTimeoutException e) {
            if (i + 1 < modes.length) {
              continue;
            }
            workerCooldownUntil.put(workerDomain, SystemClock.elapsedRealtime() + WORKER_COOLDOWN_MS);
            break;
          } catch (RawWebSocket.HandshakeException e) {
            if (e.statusCode == 429 || e.statusCode >= 500) {
              workerCooldownUntil.put(workerDomain, SystemClock.elapsedRealtime() + WORKER_COOLDOWN_MS);
            }
            break;
          } catch (IOException e) {
            workerCooldownUntil.put(workerDomain, SystemClock.elapsedRealtime() + WORKER_COOLDOWN_MS);
            break;
          }
        }
      }
    } catch (Throwable ignored) { }
    return null;
  }

  @Nullable
  private Socket connectTcpFallback (String dst, int port, byte[] relayInit) {
    String key = dst + ":" + port;
    long now = SystemClock.elapsedRealtime();
    Long retryAt = tcpRetryAfter.get(key);
    if (retryAt != null && now < retryAt) {
      return null;
    }

    Socket remote = new Socket();
    try {
      remote.connect(new InetSocketAddress(dst, port), 10_000);
      remote.setTcpNoDelay(true);
      OutputStream out = remote.getOutputStream();
      out.write(relayInit);
      out.flush();
      tcpFailures.remove(key);
      tcpRetryAfter.remove(key);
      return remote;
    } catch (IOException e) {
      closeQuietly(remote);
      int failures = tcpFailures.getOrDefault(key, 0) + 1;
      tcpFailures.put(key, failures);
      long delay = Math.min(TCP_BACKOFF_INITIAL_MS << Math.min(failures - 1, 7), TCP_BACKOFF_MAX_MS);
      tcpRetryAfter.put(key, SystemClock.elapsedRealtime() + delay);
      return null;
    }
  }

  private void bridgeWs (
    Socket clientSocket,
    InputStream clientIn,
    OutputStream clientOut,
    RawWebSocket ws,
    TgWsCrypto.CryptoCtx ctx,
    @Nullable TgWsCrypto.MsgSplitter splitter
  ) {
    ExecutorService exec = ioExecutor;
    if (exec == null || exec.isShutdown()) {
      return;
    }
    AtomicBoolean closed = new AtomicBoolean(false);
    Thread downThread = new Thread(() -> {
      try {
        while (!closed.get() && running.get()) {
          byte[] data = ws.recv();
          if (data == null) {
            break;
          }
          stats.bytesDown.addAndGet(data.length);
          byte[] plain = ctx.decryptFromTelegram(data, 0, data.length);
          byte[] out = ctx.encryptToClient(plain, 0, plain.length);
          clientOut.write(out);
          clientOut.flush();
        }
      } catch (Throwable ignored) {
      } finally {
        closed.set(true);
        ws.close();
        closeQuietly(clientSocket);
      }
    }, "TgWsProxy-Down");
    downThread.setDaemon(true);
    downThread.start();

    try {
      byte[] buf = new byte[65536];
      while (!closed.get() && running.get()) {
        int read = clientIn.read(buf);
        if (read == -1) {
          break;
        }
        stats.bytesUp.addAndGet(read);
        byte[] plain = ctx.decryptFromClient(buf, 0, read);
        byte[] encrypted = ctx.encryptToTelegram(plain, 0, plain.length);
        if (splitter != null) {
          List<byte[]> parts = splitter.split(encrypted, plain);
          if (parts.isEmpty()) {
            continue;
          }
          if (parts.size() == 1) {
            ws.sendBinary(parts.get(0));
          } else {
            ws.sendBatch(parts);
          }
        } else {
          ws.sendBinary(encrypted);
        }
      }
    } catch (Throwable ignored) {
    } finally {
      closed.set(true);
      ws.close();
      closeQuietly(clientSocket);
      try {
        downThread.join(1500);
      } catch (InterruptedException ignored) { }
    }
  }

  private void bridgeTcp (
    Socket clientSocket,
    InputStream clientIn,
    OutputStream clientOut,
    Socket remoteSocket,
    TgWsCrypto.CryptoCtx ctx
  ) throws IOException {
    InputStream remoteIn = new BufferedInputStream(remoteSocket.getInputStream(), 65536);
    OutputStream remoteOut = new BufferedOutputStream(remoteSocket.getOutputStream(), 65536);
    AtomicBoolean closed = new AtomicBoolean(false);

    Thread downThread = new Thread(() -> {
      try {
        byte[] buf = new byte[65536];
        while (!closed.get() && running.get()) {
          int read = remoteIn.read(buf);
          if (read == -1) {
            break;
          }
          stats.bytesDown.addAndGet(read);
          byte[] plain = ctx.decryptFromTelegram(buf, 0, read);
          byte[] out = ctx.encryptToClient(plain, 0, plain.length);
          clientOut.write(out);
          clientOut.flush();
        }
      } catch (Throwable ignored) {
      } finally {
        closed.set(true);
        closeQuietly(remoteSocket);
        closeQuietly(clientSocket);
      }
    }, "TgWsProxy-TcpDown");
    downThread.setDaemon(true);
    downThread.start();

    try {
      byte[] buf = new byte[65536];
      while (!closed.get() && running.get()) {
        int read = clientIn.read(buf);
        if (read == -1) {
          break;
        }
        stats.bytesUp.addAndGet(read);
        byte[] plain = ctx.decryptFromClient(buf, 0, read);
        byte[] out = ctx.encryptToTelegram(plain, 0, plain.length);
        remoteOut.write(out);
        remoteOut.flush();
      }
    } catch (Throwable ignored) {
    } finally {
      closed.set(true);
      closeQuietly(remoteSocket);
      closeQuietly(clientSocket);
      try {
        downThread.join(1500);
      } catch (InterruptedException ignored) { }
    }
  }

  private static String poolKey (int dc, boolean isMedia, boolean isTestDc) {
    return dc + ":" + (isMedia ? "m" : "g") + ":" + (isTestDc ? "t" : "p");
  }

  @Nullable
  private RawWebSocket borrowFromPool (int dc, boolean isMedia, boolean isTestDc, String targetIp) {
    String key = poolKey(dc, isMedia, isTestDc);
    Deque<PooledWs> bucket = wsPool.get(key);
    RawWebSocket found = null;
    if (bucket != null) {
      long now = SystemClock.elapsedRealtime();
      synchronized (bucket) {
        while (!bucket.isEmpty()) {
          PooledWs entry = bucket.pollFirst();
          if (entry == null) {
            break;
          }
          if (entry.ws.isClosed() || (now - entry.createdAtMs) >= WS_POOL_MAX_AGE_MS) {
            entry.ws.close();
            continue;
          }
          found = entry.ws;
          break;
        }
      }
    }
    schedulePoolRefill(dc, isMedia, isTestDc, targetIp);
    return found;
  }

  // region @MadeByLLM("gpt-5", id = "proxy-pool-shutdown")
  private synchronized void schedulePoolRefill (
    int dc,
    boolean isMedia,
    boolean isTestDc,
    String targetIp
  ) {
    ExecutorService exec = ioExecutor;
    if (!running.get() || exec == null || exec.isShutdown()) {
      return;
    }
    String key = poolKey(dc, isMedia, isTestDc);
    AtomicBoolean flag = poolRefilling.computeIfAbsent(key, k -> new AtomicBoolean(false));
    if (!flag.compareAndSet(false, true)) {
      return;
    }
    Deque<PooledWs> bucket = wsPool.computeIfAbsent(key, k -> new ArrayDeque<>());
    exec.execute(() -> {
      try {
        int currentSize;
        synchronized (bucket) {
          currentSize = bucket.size();
        }
        int needed = POOL_SIZE_PER_KEY - currentSize;
        for (int i = 0; i < needed && running.get() && !exec.isShutdown(); i++) {
          RawWebSocket ws = connectDirectWs(targetIp, dc, isMedia, isTestDc);
          if (ws == null) {
            break;
          }
          synchronized (bucket) {
            if (running.get() && !exec.isShutdown() && bucket.size() < POOL_SIZE_PER_KEY) {
              bucket.addLast(new PooledWs(ws, SystemClock.elapsedRealtime()));
              continue;
            }
          }
          ws.close();
          break;
        }
      } finally {
        flag.set(false);
      }
    });
  }
  // endregion

  private void pruneWsPool () {
    long now = SystemClock.elapsedRealtime();
    for (Deque<PooledWs> bucket : wsPool.values()) {
      synchronized (bucket) {
        int count = bucket.size();
        for (int i = 0; i < count; i++) {
          PooledWs entry = bucket.pollFirst();
          if (entry == null) {
            break;
          }
          if (entry.ws.isClosed() || (now - entry.createdAtMs) >= WS_POOL_MAX_AGE_MS) {
            entry.ws.close();
          } else {
            bucket.addLast(entry);
          }
        }
      }
    }
  }

  private void clearWsPool () {
    for (Deque<PooledWs> bucket : wsPool.values()) {
      synchronized (bucket) {
        while (!bucket.isEmpty()) {
          PooledWs entry = bucket.pollFirst();
          if (entry != null) {
            entry.ws.close();
          }
        }
      }
    }
    wsPool.clear();
    poolRefilling.clear();
  }

  private void notifyListener () {
    Listener l = listener;
    if (l != null) {
      l.onStatsUpdated();
    }
  }

  private static byte[] readExact (InputStream in, int length) throws IOException {
    byte[] buf = new byte[length];
    int offset = 0;
    while (offset < length) {
      int read = in.read(buf, offset, length - offset);
      if (read == -1) {
        throw new EOFException("Client disconnected before reading " + length + " bytes");
      }
      offset += read;
    }
    return buf;
  }

  private static void closeQuietly (@Nullable Socket s) {
    if (s != null) {
      try {
        s.close();
      } catch (IOException ignored) { }
    }
  }
}
