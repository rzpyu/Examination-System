package com.exam.security;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.Date;

/** Database backed revocation survives restarts and works across backend replicas. */
@Service @RequiredArgsConstructor
public class TokenRevocationService {
    private final JdbcTemplate jdbc;
    public boolean isRevoked(String token) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM revoked_token WHERE token_hash = ?", Long.class, hash(token)) > 0;
    }
    public void revoke(String token, Date expiresAt) {
        try { jdbc.update("INSERT INTO revoked_token(token_hash, expires_at) VALUES (?, ?)", hash(token), new Timestamp(expiresAt.getTime())); }
        catch (DuplicateKeyException ignored) { /* logout is idempotent */ }
    }
    public static String hash(String value) {
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();
            for(byte b:bytes) hex.append(String.format("%02x",b & 0xff));
            return hex.toString();
        } catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=3600000L)
    public void removeExpired() { jdbc.update("DELETE FROM revoked_token WHERE expires_at < CURRENT_TIMESTAMP"); }
}
