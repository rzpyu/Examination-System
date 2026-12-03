package com.exam.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Component
/** 签发和解析 JWT，载荷里带 uid、username、role。 */
public class JwtUtil {

    private final SecretKey key;
    private final long expireMs;

    public JwtUtil(@Value("${exam.jwt-secret}") String secret,
                   @Value("${exam.jwt-expire-hours}") long hours) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMs = hours * 3600_000L;
    }

    public String createToken(Long userId, String username, String role, String passwordHash) {
        Date now = new Date();
        return Jwts.builder()
                .setSubject(username)
                .setId(java.util.UUID.randomUUID().toString())
                .claim("credential", TokenRevocationService.hash(passwordHash))
                .claim("uid", userId)
                .claim("role", role)
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + expireMs))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parserBuilder().setSigningKey(key).build()
                .parseClaimsJws(token).getBody();
    }
}
