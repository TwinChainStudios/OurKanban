package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ApiKey;
import com.twinchainstudios.ourkanban.api.model.ApiRequestLog;
import com.twinchainstudios.ourkanban.api.model.OAuthGrant;
import com.twinchainstudios.ourkanban.api.repo.ApiKeyRepo;
import com.twinchainstudios.ourkanban.api.repo.ApiRequestLogRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthGrantRepo;
import com.twinchainstudios.ourkanban.api.service.Access;
import com.twinchainstudios.ourkanban.api.service.ActivityService;
import com.twinchainstudios.ourkanban.api.service.Diff;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class ApiKeysController {

    private final ApiKeyRepo keys;
    private final ApiRequestLogRepo requestLog;
    private final OAuthGrantRepo grants;
    private final Access access;
    private final ActivityService activity;

    public ApiKeysController(ApiKeyRepo keys, ApiRequestLogRepo requestLog, OAuthGrantRepo grants, Access access, ActivityService activity) {
        this.keys = keys;
        this.requestLog = requestLog;
        this.grants = grants;
        this.access = access;
        this.activity = activity;
    }

    public static Map<String, Object> view(ApiKey k, String secret) {
        Map<String, Object> m = J.obj(
                "id", Ids.enc(Ids.KEY, k.id),
                "name", k.name,
                "prefix", k.prefix,
                "scopes", J.csv(k.scopes),
                "projectIds", k.projectIds == null ? null : J.csv(k.projectIds),
                "workGroupIds", k.workGroupIds == null ? null : J.csv(k.workGroupIds),
                "ipAllowlist", k.ipAllowlist == null ? null : J.csv(k.ipAllowlist),
                "expiresAt", k.expiresAt,
                "lastUsedAt", k.lastUsedAt,
                "lastUsedIp", k.lastUsedIp,
                "createdAt", k.createdAt,
                "updatedAt", k.updatedAt);
        if (secret != null) m.put("secret", secret);
        return m;
    }

    private ApiKey mine(String id) {
        return keys.findById(Ids.dec(Ids.KEY, id))
                .filter(k -> k.userId.equals(access.ctx().userId) && k.revokedAt == null)
                .orElseThrow(() -> ApiException.notFound("API key"));
    }

    @GetMapping("/api-keys")
    @RequireScope("keys:manage")
    public Map<String, Object> list(HttpServletRequest req) {
        return ListQuery.of(req).page(keys.findByUserIdAndRevokedAtIsNullOrderByIdDesc(access.ctx().userId),
                Map.of("createdAt", ListQuery.by(k -> k.createdAt), "name", ListQuery.by(k -> k.name),
                        "lastUsedAt", ListQuery.by(k -> k.lastUsedAt)),
                k -> view(k, null));
    }

    @PostMapping("/api-keys")
    @RequireScope("keys:manage")
    public ResponseEntity<Object> create(@RequestBody(required = false) JsonNode body) {
        Patch p = new Patch(body);
        ApiKey k = new ApiKey();
        k.userId = access.ctx().userId;
        k.name = p.str("name", 100);
        if (k.name == null || k.name.isBlank()) throw ApiException.invalid("name", "blank", "must not be blank");
        applyRestrictions(k, p, true);
        String secret = newSecret(k);
        keys.save(k);
        activity.event("apikey.created").subject("API_KEY", Ids.enc(Ids.KEY, k.id), k.name)
                .data(J.obj("scopes", J.csv(k.scopes))).save();
        return ResponseEntity.status(HttpStatus.CREATED).body(view(k, secret));
    }

    private void applyRestrictions(ApiKey k, Patch p, boolean creating) {
        if (p.has("scopes") || creating) {
            List<String> scopes = p.strList("scopes");
            if (scopes == null || scopes.isEmpty()) throw ApiException.invalid("scopes", "required", "must list at least one scope");
            for (String s : scopes) {
                if (!Scopes.ALL.contains(s)) throw ApiException.invalid("scopes", "unknown", "contains an unknown scope: " + s);
            }
            // A key can never be given more than the token creating it has.
            ApiContext c = access.ctx();
            if (c.isScoped()) {
                for (String s : Scopes.expand(scopes)) {
                    if (!c.scopes.contains(s)) throw ApiException.invalid("scopes", "exceeds_token", "cannot grant `" + s + "`, which this token does not have");
                }
            }
            k.scopes = String.join(",", new LinkedHashSet<>(scopes));
        }
        if (p.has("projectIds")) {
            List<Long> ids = p.ids("projectIds", Ids.PROJECT);
            if (ids != null) ids.forEach(id -> access.projectById(id, null));
            k.projectIds = ids == null ? null : J.joinCsv(ids.stream().map(id -> Ids.enc(Ids.PROJECT, id)).toList());
        }
        if (p.has("workGroupIds")) {
            List<String> raw = p.strList("workGroupIds");
            if (raw != null) raw.forEach(access::group);
            k.workGroupIds = J.joinCsv(raw);
        }
        if (p.has("ipAllowlist")) {
            List<String> cidrs = p.strList("ipAllowlist");
            if (cidrs != null) {
                for (String c : cidrs) {
                    if (!c.matches("[0-9a-fA-F.:]+(/\\d{1,3})?")) throw ApiException.invalid("ipAllowlist", "format", "contains an invalid CIDR: " + c);
                }
            }
            k.ipAllowlist = J.joinCsv(cidrs);
        }
        if (p.has("expiresAt")) {
            Instant exp = p.instant("expiresAt");
            if (exp != null && exp.isBefore(Instant.now())) throw ApiException.invalid("expiresAt", "past", "must be in the future");
            k.expiresAt = exp;
        }
    }

    private static String newSecret(ApiKey k) {
        String secret = ApiKeyAuthFilter.KEY_PREFIX + "live_" + Hashing.randomToken(40);
        k.secretHash = Hashing.sha256(secret);
        k.prefix = secret.substring(0, 13);
        return secret;
    }

    @GetMapping("/api-keys/{keyId}")
    @RequireScope("keys:manage")
    public Map<String, Object> get(@PathVariable String keyId) {
        return view(mine(keyId), null);
    }

    @PatchMapping("/api-keys/{keyId}")
    @RequireScope("keys:manage")
    public Map<String, Object> update(@PathVariable String keyId, @RequestBody(required = false) JsonNode body) {
        ApiKey k = mine(keyId);
        Patch p = new Patch(body);
        Diff d = new Diff();
        String oldScopes = k.scopes;
        if (p.has("name")) {
            String n = p.str("name", 100);
            if (n == null || n.isBlank()) throw ApiException.invalid("name", "blank", "must not be blank");
            d.put("name", k.name, n);
            k.name = n;
        }
        applyRestrictions(k, p, false);
        d.put("scopes", oldScopes, k.scopes);
        k.updatedAt = Instant.now();
        activity.event("apikey.updated").subject("API_KEY", Ids.enc(Ids.KEY, k.id), k.name).changes(d).save();
        return view(k, null);
    }

    @PostMapping("/api-keys/{keyId}/rotate")
    @RequireScope("keys:manage")
    public Map<String, Object> rotate(@PathVariable String keyId, @RequestBody(required = false) JsonNode body) {
        ApiKey k = mine(keyId);
        Integer grace = new Patch(body).integer("graceSeconds");
        if (grace != null && (grace < 0 || grace > 86400)) throw ApiException.invalid("graceSeconds", "range", "must be between 0 and 86400");
        if (grace != null && grace > 0) {
            k.previousSecretHash = k.secretHash;
            k.previousSecretExpiresAt = Instant.now().plusSeconds(grace);
        } else {
            k.previousSecretHash = null;
            k.previousSecretExpiresAt = null;
        }
        String secret = newSecret(k);
        k.updatedAt = Instant.now();
        activity.event("apikey.rotated").subject("API_KEY", Ids.enc(Ids.KEY, k.id), k.name).save();
        return view(k, secret);
    }

    @DeleteMapping("/api-keys/{keyId}")
    @RequireScope("keys:manage")
    public ResponseEntity<Void> revoke(@PathVariable String keyId) {
        ApiKey k = mine(keyId);
        k.revokedAt = Instant.now();
        activity.event("apikey.revoked").subject("API_KEY", Ids.enc(Ids.KEY, k.id), k.name).save();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api-keys/{keyId}/usage")
    @RequireScope("keys:manage")
    public Map<String, Object> usage(@PathVariable String keyId, HttpServletRequest req) {
        ApiKey k = mine(keyId);
        ListQuery q = ListQuery.of(req);
        Instant to = q.param("to") == null ? Instant.now() : Patch.parseInstant("to", q.param("to"));
        Instant from = q.param("from") == null ? to.minus(Duration.ofDays(7)) : Patch.parseInstant("from", q.param("from"));
        String granularity = Optional.ofNullable(q.param("granularity")).orElse("day");
        if (!granularity.equals("day") && !granularity.equals("hour")) throw ApiException.badRequest("granularity must be `hour` or `day`");
        ChronoUnit unit = granularity.equals("hour") ? ChronoUnit.HOURS : ChronoUnit.DAYS;
        List<ApiRequestLog> calls = requestLog.findByApiKeyIdAndAtBetweenOrderByAtDesc(k.id, from, to);
        TreeMap<Instant, long[]> buckets = new TreeMap<>();
        for (ApiRequestLog l : calls) {
            long[] b = buckets.computeIfAbsent(l.at.truncatedTo(unit), x -> new long[2]);
            b[0]++;
            if (l.status >= 400) b[1]++;
        }
        List<Object> series = new ArrayList<>();
        buckets.forEach((t, b) -> series.add(J.obj("start", t, "requests", b[0], "errors", b[1])));
        List<Object> recent = calls.stream().limit(20).map(l -> (Object) J.obj("at", l.at, "method", l.method, "path", l.path,
                "status", l.status, "durationMs", l.durationMs)).toList();
        return J.obj("keyId", Ids.enc(Ids.KEY, k.id), "from", from, "to", to, "granularity", granularity,
                "totalRequests", calls.size(), "totalErrors", calls.stream().filter(l -> l.status >= 400).count(),
                "series", series, "recentCalls", recent);
    }

    @GetMapping("/oauth/grants")
    @RequireScope("keys:manage")
    public Map<String, Object> grants(HttpServletRequest req) {
        return ListQuery.of(req).page(grants.findByUserIdAndRevokedAtIsNullOrderByIdDesc(access.ctx().userId),
                Map.of("createdAt", ListQuery.by(g -> g.createdAt)),
                g -> J.obj("id", Ids.enc(Ids.GRANT, g.id), "appName", g.appName, "clientId", g.clientId,
                        "scopes", J.csv(g.scopes), "createdAt", g.createdAt, "lastUsedAt", g.lastUsedAt));
    }

    @DeleteMapping("/oauth/grants/{grantId}")
    @RequireScope("keys:manage")
    public ResponseEntity<Void> revokeGrant(@PathVariable String grantId) {
        OAuthGrant g = grants.findById(Ids.dec(Ids.GRANT, grantId))
                .filter(x -> x.userId.equals(access.ctx().userId) && x.revokedAt == null)
                .orElseThrow(() -> ApiException.notFound("Grant"));
        g.revokedAt = Instant.now(); // its access and refresh tokens stop working at once
        activity.event("app.revoked").subject("OAUTH_APP", Ids.enc(Ids.GRANT, g.id), g.appName).save();
        return ResponseEntity.noContent().build();
    }
}
