package com.logsearch.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * JWT Token工具类
 * 负责JWT Token的生成、解析、验证
 */
@Slf4j
@Component
public class JwtTokenUtil {

    /**
     * JWT密钥
     */
    @Value("${jwt.secret:log-search-system-jwt-secret-key-must-be-at-least-256-bits-long}")
    private String secret;

    /**
     * Token过期时间（毫秒），默认24小时
     */
    @Value("${jwt.expiration-ms:86400000}")
    private long expirationMs;

    /**
     * Token签发者
     */
    @Value("${jwt.issuer:log-search-system}")
    private String issuer;

    /**
     * 生成JWT密钥
     */
    private SecretKey getSigningKey() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    /**
     * 生成Token
     * @param username 用户名
     * @param role 角色
     * @param extraClaims 额外声明
     * @return JWT Token
     */
    public String generateToken(String username, String role, Map<String, Object> extraClaims) {
        Map<String, Object> claims = new HashMap<>();
        
        if (extraClaims != null) {
            claims.putAll(extraClaims);
        }
        
        claims.put("username", username);
        claims.put("role", role);
        
        Date now = new Date();
        Date expiration = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
            .setClaims(claims)
            .setSubject(username)
            .setIssuedAt(now)
            .setExpiration(expiration)
            .setIssuer(issuer)
            .signWith(getSigningKey())
            .compact();
    }

    /**
     * 生成Token（简化版本）
     * @param username 用户名
     * @param role 角色
     * @return JWT Token
     */
    public String generateToken(String username, String role) {
        return generateToken(username, role, null);
    }

    /**
     * 从Token中获取用户名
     * @param token JWT Token
     * @return 用户名
     */
    public String getUsernameFromToken(String token) {
        return getClaimFromToken(token, Claims::getSubject);
    }

    /**
     * 从Token中获取角色
     * @param token JWT Token
     * @return 角色名称
     */
    public String getRoleFromToken(String token) {
        return getClaimFromToken(token, claims -> claims.get("role", String.class));
    }

    /**
     * 从Token中获取过期时间
     * @param token JWT Token
     * @return 过期时间
     */
    public Date getExpirationDateFromToken(String token) {
        return getClaimFromToken(token, Claims::getExpiration);
    }

    /**
     * 从Token中获取指定声明
     * @param token JWT Token
     * @param claimsResolver 声明解析器
     * @return 声明值
     */
    public <T> T getClaimFromToken(String token, java.util.function.Function<Claims, T> claimsResolver) {
        final Claims claims = getAllClaimsFromToken(token);
        return claims != null ? claimsResolver.apply(claims) : null;
    }

    /**
     * 获取Token中的所有声明
     * @param token JWT Token
     * @return Claims对象
     */
    private Claims getAllClaimsFromToken(String token) {
        try {
            return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
        } catch (ExpiredJwtException e) {
            log.warn("Token已过期: {}", e.getMessage());
            return e.getClaims();
        } catch (UnsupportedJwtException e) {
            log.warn("不支持的JWT格式: {}", e.getMessage());
            return null;
        } catch (MalformedJwtException e) {
            log.warn("无效的JWT格式: {}", e.getMessage());
            return null;
        } catch (SignatureException e) {
            log.warn("JWT签名验证失败: {}", e.getMessage());
            return null;
        } catch (IllegalArgumentException e) {
            log.warn("JWT声明为空: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 检查Token是否过期
     * @param token JWT Token
     * @return 如果过期返回true
     */
    public boolean isTokenExpired(String token) {
        try {
            final Date expiration = getExpirationDateFromToken(token);
            return expiration != null && expiration.before(new Date());
        } catch (ExpiredJwtException e) {
            return true;
        }
    }

    /**
     * 验证Token是否有效
     * @param token JWT Token
     * @param username 用户名
     * @return 如果有效返回true
     */
    public boolean validateToken(String token, String username) {
        if (token == null || token.trim().isEmpty()) {
            return false;
        }
        
        try {
            final String tokenUsername = getUsernameFromToken(token);
            return (tokenUsername != null && 
                    tokenUsername.equals(username) && 
                    !isTokenExpired(token));
        } catch (Exception e) {
            log.error("验证Token失败", e);
            return false;
        }
    }

    /**
     * 验证Token是否有效（仅检查Token本身）
     * @param token JWT Token
     * @return 如果有效返回true
     */
    public boolean validateToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            return false;
        }
        
        try {
            Claims claims = getAllClaimsFromToken(token);
            return claims != null && !isTokenExpired(token);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 刷新Token
     * @param token 原Token
     * @return 新Token，如果原Token无效则返回null
     */
    public String refreshToken(String token) {
        if (!validateToken(token)) {
            return null;
        }
        
        String username = getUsernameFromToken(token);
        String role = getRoleFromToken(token);
        
        return generateToken(username, role);
    }

    /**
     * 获取Token剩余有效时间（毫秒）
     * @param token JWT Token
     * @return 剩余时间，如果已过期返回0
     */
    public long getRemainingTimeMs(String token) {
        if (token == null) {
            return 0;
        }
        
        Date expiration = getExpirationDateFromToken(token);
        if (expiration == null) {
            return 0;
        }
        
        long remaining = expiration.getTime() - System.currentTimeMillis();
        return Math.max(0, remaining);
    }

    /**
     * 从Token中获取所有声明
     * @param token JWT Token
     * @return 声明Map
     */
    public Map<String, Object> getAllClaims(String token) {
        Claims claims = getAllClaimsFromToken(token);
        if (claims == null) {
            return new HashMap<>();
        }
        
        return new HashMap<>(claims);
    }
}
