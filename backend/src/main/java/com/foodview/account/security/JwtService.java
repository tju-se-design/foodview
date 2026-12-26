package com.foodview.account.security;

import com.foodview.account.enums.AccountRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * 仅负责签发最小载荷的无状态 JWT（sub、role、jti、iat、exp）。
 * 不在 Token 中写入档口/食堂绑定与启用态，防止调岗或停用后在 7 天有效期内持续越权。
 */
@Service
public class JwtService {

    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    public static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JwtEncoder jwtEncoder;
    private final long expirationDays;
    private final Clock clock;

    @Autowired
    public JwtService(JwtEncoder jwtEncoder, FoodviewSecurityProperties properties) {
        this(jwtEncoder, properties.jwt().effectiveExpirationDays(), Clock.system(APP_ZONE));
    }

    JwtService(JwtEncoder jwtEncoder, long expirationDays, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.expirationDays = expirationDays;
        this.clock = clock;
    }

    public IssuedToken issueToken(Long accountId, AccountRole role) {
        Instant issuedInstant = Instant.now(clock);
        Instant expiresInstant = issuedInstant.plus(expirationDays, ChronoUnit.DAYS);
        String jti = UUID.randomUUID().toString().replace("-", "");

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(accountId))
                .id(jti)
                .issuedAt(issuedInstant)
                .expiresAt(expiresInstant)
                .claim("role", role.name())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        return new IssuedToken(
                token,
                jti,
                LocalDateTime.ofInstant(issuedInstant, APP_ZONE),
                LocalDateTime.ofInstant(expiresInstant, APP_ZONE)
        );
    }

    public record IssuedToken(String token, String jti, LocalDateTime issuedAt, LocalDateTime expiredAt) {
    }
}
