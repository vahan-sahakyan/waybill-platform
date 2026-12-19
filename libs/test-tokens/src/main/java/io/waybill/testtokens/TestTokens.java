package io.waybill.testtokens;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** An identity provider for tests: signs tokens, and serves the key to check them with. */
public final class TestTokens {

    private static final String ISSUER = "http://issuer.test";

    private final RSAKey key = newKey();
    private final HttpServer server;

    public TestTokens() {
        try {
            server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] keys = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        server.createContext(
                "/",
                exchange -> {
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, keys.length);
                    exchange.getResponseBody().write(keys);
                    exchange.close();
                });
        server.start();
    }

    /** What a service needs to trust these tokens. */
    public Map<String, String> properties() {
        var jwt = "spring.security.oauth2.resourceserver.jwt.";
        return Map.of(
                jwt + "issuer-uri",
                ISSUER,
                jwt + "jwk-set-uri",
                "http://localhost:" + server.getAddress().getPort());
    }

    public String valid(String user, String role) {
        return sign(key, user, role, claims -> {});
    }

    public String expired(String user, String role) {
        var past = Date.from(Instant.now().minus(Duration.ofMinutes(5)));
        return sign(key, user, role, claims -> claims.expirationTime(past));
    }

    public String forAnotherAudience(String user, String role) {
        return sign(key, user, role, claims -> claims.audience("another"));
    }

    public String fromAnotherIssuer(String user, String role) {
        return sign(key, user, role, claims -> claims.issuer("http://another.test"));
    }

    /** The right claims, signed with a key nobody trusts. */
    public String forged(String user, String role) {
        return sign(newKey(), user, role, claims -> {});
    }

    private static String sign(
            RSAKey key, String user, String role, Consumer<JWTClaimsSet.Builder> change) {
        var claims =
                new JWTClaimsSet.Builder()
                        .issuer(ISSUER)
                        .audience("waybill")
                        .subject("id-of-" + user)
                        .claim("preferred_username", user)
                        .claim("roles", List.of(role))
                        .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(5))));
        change.accept(claims);
        try {
            var header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build();
            var token = new SignedJWT(header, claims.build());
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
