package com.stockmaster.service;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window rate limiter protecting the login endpoint against brute-force attacks.
 */
@Service
public class LoginRateLimiterService {

    private static final int DEFAULT_MAX_ATTEMPTS_PER_USER_IP = 5;
    private static final int DEFAULT_MAX_ATTEMPTS_PER_IP = 15;
    private static final long DEFAULT_WINDOW_MILLIS = 15 * 60 * 1000L;

    private final int maxAttemptsPerUserIp;
    private final int maxAttemptsPerIp;
    private final long windowMillis;

    private final Map<String, Deque<Long>> userIpFailures = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> ipFailures = new ConcurrentHashMap<>();

    public LoginRateLimiterService() {
        this(DEFAULT_MAX_ATTEMPTS_PER_USER_IP, DEFAULT_MAX_ATTEMPTS_PER_IP, DEFAULT_WINDOW_MILLIS);
    }

    public LoginRateLimiterService(int maxAttemptsPerUserIp, int maxAttemptsPerIp, long windowMillis) {
        this.maxAttemptsPerUserIp = maxAttemptsPerUserIp;
        this.maxAttemptsPerIp = maxAttemptsPerIp;
        this.windowMillis = windowMillis;
    }

    public boolean isBlocked(String clientIp, String username) {
        long now = Instant.now().toEpochMilli();
        String safeIp = normalizeIp(clientIp);
        String userKey = buildUserIpKey(safeIp, username);

        return countRecentAttempts(userIpFailures, userKey, now) >= maxAttemptsPerUserIp
                || countRecentAttempts(ipFailures, safeIp, now) >= maxAttemptsPerIp;
    }

    public void recordFailure(String clientIp, String username) {
        long now = Instant.now().toEpochMilli();
        String safeIp = normalizeIp(clientIp);
        String userKey = buildUserIpKey(safeIp, username);

        addAttempt(userIpFailures, userKey, now);
        addAttempt(ipFailures, safeIp, now);
    }

    public void resetAttempts(String clientIp, String username) {
        String safeIp = normalizeIp(clientIp);
        userIpFailures.remove(buildUserIpKey(safeIp, username));
    }

    private int countRecentAttempts(Map<String, Deque<Long>> store, String key, long now) {
        Deque<Long> deque = store.get(key);
        if (deque == null) {
            return 0;
        }
        synchronized (deque) {
            pruneExpired(deque, now);
            return deque.size();
        }
    }

    private void addAttempt(Map<String, Deque<Long>> store, String key, long now) {
        Deque<Long> deque = store.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            pruneExpired(deque, now);
            deque.addLast(now);
        }
    }

    private void pruneExpired(Deque<Long> deque, long now) {
        long cutoff = now - windowMillis;
        while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
            deque.removeFirst();
        }
    }

    private String normalizeIp(String ip) {
        return (ip == null || ip.isBlank()) ? "unknown" : ip.trim();
    }

    private String buildUserIpKey(String ip, String username) {
        String normUser = (username == null) ? "" : username.trim().toLowerCase();
        return ip + "::" + normUser;
    }
}
