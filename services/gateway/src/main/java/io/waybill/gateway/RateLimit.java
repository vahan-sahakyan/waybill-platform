package io.waybill.gateway;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/** Refuses a user who asks too much, the others do not notice. Counted per instance. */
class RateLimit extends OncePerRequestFilter {

    private final RateLimitProperties limit;

    // a bucket untouched for a minute is full again, so nothing is lost by forgetting it
    private final Cache<String, Bucket> buckets;

    RateLimit(RateLimitProperties limit) {
        this.limit = limit;
        long refill = Math.ceilDiv(limit.burst(), limit.perSecond());
        this.buckets =
                Caffeine.newBuilder().expireAfterAccess(Duration.ofSeconds(refill + 60)).build();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var user = request.getUserPrincipal();
        if (user == null || buckets.get(user.getName(), name -> newBucket()).tryConsume(1)) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, "1");
        // not sendError: that asks for the error page, which security refuses with another status
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(b ->
                        b.capacity(limit.burst())
                                .refillGreedy(limit.perSecond(), Duration.ofSeconds(1)))
                .build();
    }
}
