/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages Cloudflare proxy fallback domains, periodic GitHub pool refreshes,
 * per-DC active domain selection, and TLS/plain timeout cooldowns.
 */
public final class CfDomainBalancer {
  private static final String CFPROXY_DOMAINS_URL =
    "https://raw.githubusercontent.com/Flowseal/tg-ws-proxy/main/.github/cfproxy-domains.txt";
  private static final int MIN_VALID_DOMAINS = 3;
  private static final long CF_TIMEOUT_COOLDOWN_MS = 30_000L;
  private static final int[] CF_CONNECT_TIMEOUTS_MS = {3000, 3000, 5000, 5000, 10000};
  private static final int[] KNOWN_DCS = {1, 2, 3, 4, 5, 203};

  private static final String[] CFPROXY_ENC = {
    "virkgj.com",
    "vmmzovy.com",
    "mkuosckvso.com",
    "zaewayzmplad.com",
    "twdmbzcm.com",
    "awzwsldi.com",
    "clngqrflngqin.com",
    "tjacxbqtj.com",
    "bxaxtxmrw.com",
    "dmohrsgmohcrwb.com",
    "vwbmtmoi.com",
    "khgrre.com",
    "ulihssf.com",
    "tmhqsdqmfpmk.com",
    "xwuwoqbm.com",
    "orgcnunpj.com",
    "zhkuldz.com",
    "zypoljnslxa.com",
    "efabnxaowuzs.com",
    "zaftuzsftqdq.com"
  };

  private static final String DECODED_SUFFIX = ".co.uk";

  public static final class ConnectResult {
    public final RawWebSocket ws;
    public final String baseDomain;

    ConnectResult (RawWebSocket ws, String baseDomain) {
      this.ws = ws;
      this.baseDomain = baseDomain;
    }
  }

  private final Random random = new Random();
  private volatile List<String> domains = Collections.emptyList();
  private final Map<Integer, String> dcToDomain = new ConcurrentHashMap<>();
  private final Map<String, Long> timeoutUntil = new ConcurrentHashMap<>();
  private final AtomicInteger tlsSuccessCount = new AtomicInteger();
  private final AtomicInteger plainSuccessCount = new AtomicInteger();

  public CfDomainBalancer () {
    updateDomains(getDefaultDomains());
  }

  @NonNull
  public static List<String> getDefaultDomains () {
    List<String> out = new ArrayList<>(CFPROXY_ENC.length);
    for (String enc : CFPROXY_ENC) {
      out.add(decodeDomain(enc));
    }
    return normalizeDomainPool(out);
  }

  private static String decodeDomain (String s) {
    if (!s.endsWith(".com")) {
      return s;
    }
    String p = s.substring(0, s.length() - 4);
    int n = 0;
    for (int i = 0; i < p.length(); i++) {
      if (Character.isLetter(p.charAt(i))) {
        n++;
      }
    }
    StringBuilder sb = new StringBuilder(p.length() + DECODED_SUFFIX.length());
    for (int i = 0; i < p.length(); i++) {
      char c = p.charAt(i);
      if (Character.isLetter(c)) {
        char base = c >= 'a' ? 'a' : 'A';
        int shifted = ((c - base - n) % 26 + 26) % 26;
        sb.append((char) (base + shifted));
      } else {
        sb.append(c);
      }
    }
    sb.append(DECODED_SUFFIX);
    return sb.toString();
  }

  public static boolean isValidDomain (@Nullable String domain) {
    if (domain == null || domain.isEmpty() || domain.length() > 253) {
      return false;
    }
    if (domain.startsWith(".") || domain.endsWith(".")) {
      return false;
    }
    String[] labels = domain.split("\\.");
    if (labels.length < 2) {
      return false;
    }
    for (String label : labels) {
      if (label.isEmpty() || label.length() > 63) {
        return false;
      }
      if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') {
        return false;
      }
      for (int i = 0; i < label.length(); i++) {
        char ch = label.charAt(i);
        if (!Character.isLetterOrDigit(ch) && ch != '-') {
          return false;
        }
      }
    }
    String tld = labels[labels.length - 1];
    if (tld.length() < 2) {
      return false;
    }
    boolean hasLetter = false;
    for (int i = 0; i < tld.length(); i++) {
      if (Character.isLetter(tld.charAt(i))) {
        hasLetter = true;
        break;
      }
    }
    return hasLetter;
  }

  @NonNull
  public static List<String> normalizeDomainPool (@NonNull List<String> raw) {
    Set<String> seen = new LinkedHashSet<>();
    for (String item : raw) {
      if (item == null) {
        continue;
      }
      String normalized = item.trim().toLowerCase(Locale.US);
      if (isValidDomain(normalized)) {
        seen.add(normalized);
      }
    }
    return new ArrayList<>(seen);
  }

  public synchronized void updateDomains (@NonNull List<String> newDomains) {
    List<String> normalized = normalizeDomainPool(newDomains);
    if (normalized.isEmpty()) {
      return;
    }
    if (new HashSet<>(this.domains).equals(new HashSet<>(normalized)) && this.domains.size() == normalized.size()) {
      return;
    }
    this.domains = Collections.unmodifiableList(normalized);
    for (int dc : KNOWN_DCS) {
      dcToDomain.put(dc, normalized.get(random.nextInt(normalized.size())));
    }
  }

  public void reset () {
    timeoutUntil.clear();
    tlsSuccessCount.set(0);
    plainSuccessCount.set(0);
  }

  public void refreshFromGitHub () {
    HttpURLConnection conn = null;
    try {
      String cacheBuster = Integer.toHexString(random.nextInt());
      URL url = new URL(CFPROXY_DOMAINS_URL + "?" + cacheBuster);
      conn = (HttpURLConnection) url.openConnection();
      conn.setConnectTimeout(10_000);
      conn.setReadTimeout(10_000);
      conn.setRequestProperty("User-Agent", "OldGramX-TgWsProxy");
      if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
        return;
      }
      List<String> decoded = new ArrayList<>();
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) {
          String trimmed = line.trim();
          if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
            decoded.add(decodeDomain(trimmed));
          }
        }
      }
      List<String> pool = normalizeDomainPool(decoded);
      if (pool.size() >= MIN_VALID_DOMAINS) {
        updateDomains(pool);
      }
    } catch (Throwable ignored) {
    } finally {
      if (conn != null) {
        conn.disconnect();
      }
    }
  }

  @NonNull
  public List<String> getDomainsForDc (int dc) {
    List<String> snapshot = this.domains;
    if (snapshot.isEmpty()) {
      return Collections.emptyList();
    }
    List<String> result = new ArrayList<>(snapshot.size());
    String active = dcToDomain.get(dc);
    if (active != null && snapshot.contains(active)) {
      result.add(active);
    }
    List<String> shuffled = new ArrayList<>(snapshot);
    Collections.shuffle(shuffled, random);
    for (String d : shuffled) {
      if (!d.equals(active)) {
        result.add(d);
      }
    }
    return result;
  }

  public void setActiveDomainForDc (int dc, @NonNull String domain) {
    dcToDomain.put(dc, domain);
  }

  @Nullable
  public ConnectResult connectForDc (int dc, boolean secureAllowed) {
    List<String> candidates = new ArrayList<>(getDomainsForDc(dc));
    if (candidates.isEmpty()) {
      return null;
    }
    boolean retrySingle = secureAllowed && candidates.size() == 1;
    if (retrySingle) {
      candidates.add(candidates.get(0));
    }

    int timeouts = 0;
    boolean tlsFirst = tlsSuccessCount.get() >= plainSuccessCount.get();
    int effectiveDc = (dc == 203) ? 2 : dc;

    for (int i = 0; i < candidates.size(); i++) {
      String base = candidates.get(i);
      String host = "kws" + effectiveDc + "." + base;
      boolean useTls = secureAllowed && (tlsFirst != ((timeouts & 1) == 1));
      if (retrySingle && i == 1 && timeouts == 0) {
        useTls = !tlsFirst;
      }

      String key = base + "|" + (useTls ? "tls" : "plain");
      long now = SystemClock.elapsedRealtime();
      Long until = timeoutUntil.get(key);
      if (until != null && now < until) {
        continue;
      }

      int attemptTimeout = CF_CONNECT_TIMEOUTS_MS[Math.min(timeouts, CF_CONNECT_TIMEOUTS_MS.length - 1)];
      try {
        RawWebSocket ws = RawWebSocket.connect(host, host, "/apiws", null, useTls, attemptTimeout);
        timeoutUntil.remove(key);
        if (useTls) {
          tlsSuccessCount.incrementAndGet();
        } else {
          plainSuccessCount.incrementAndGet();
        }
        setActiveDomainForDc(dc, base);
        return new ConnectResult(ws, base);
      } catch (java.net.SocketTimeoutException e) {
        timeoutUntil.put(key, SystemClock.elapsedRealtime() + CF_TIMEOUT_COOLDOWN_MS);
        timeouts++;
        if (timeouts >= CF_CONNECT_TIMEOUTS_MS.length) {
          break;
        }
      } catch (Throwable ignored) {
        if (retrySingle) {
          break;
        }
      }
    }
    return null;
  }
}
