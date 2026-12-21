package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.*;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.annotation.*;
import static io.fluxcore.marketing.Campaigns.*;

/**
 * 分端校验营销路由、当前权限和本人资源范围。
 *
 * <p>类型：class；源文件：MarketingController.java</p>
 * <p>创建时间：2026-12-21 12:03:19</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@RestController
@Profile("marketing-local")
class MarketingController extends PrivateEndpoint implements AutoCloseable {
    private final AdminTokens staff = new AdminTokens(AdminTokens.Domain.STAFF);
    private final AdminTokens buyers = new AdminTokens(AdminTokens.Domain.MALL);
    private final Campaigns campaigns;
    private final Claims claims;
    private final MarketingQueries queries;
    private final boolean writes;
    private final Map<Long,Integer> reads = new ConcurrentHashMap<>();

    MarketingController(ObjectMapper json, Campaigns campaigns, Claims claims, MarketingQueries queries, Environment env) {
        super(json);
        this.campaigns = campaigns;
        this.claims = claims;
        this.queries = queries;
        writes = env.getProperty("fluxcore.marketing.writes",Boolean.class,true);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedRate=1000)
    void resetLimits() {
        reads.clear();
    }

    private long authorize(HttpServletRequest req, MarketingRoute route, String trace) {
        var headers = Collections.list(req.getHeaders("Authorization"));
        if (headers.isEmpty() && route.anonymous()) {
            return 0;
        }
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true,0,"Bearer ",0,7)) {
            throw AdminTokens.invalid();
        }
        var token = headers.getFirst();
        var jwt = (route.mall ? buyers : staff).verify(token.substring(7),trace);
        AdminTokens.requireScope(jwt,route.mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
        return MarketingAccess.verify(json,route,req.getMethod(),token,trace,jwt.getSubject());
    }

    @RequestMapping("/api/admin/marketing/**")
    ResponseEntity<?> admin(HttpServletRequest req) {
        return handleMarketing(req,false);
    }

    @RequestMapping("/api/mall/marketing/**")
    ResponseEntity<?> mall(HttpServletRequest req) {
        return handleMarketing(req,true);
    }

    private ResponseEntity<?> handleMarketing(HttpServletRequest req, boolean mall) {
        String path = req.getRequestURI(), trace = (String)req.getAttribute(TraceId.KEY);
        var route = MarketingRoute.match(path);
        try {
            if (route == null || route.mall != mall) {
                throw new Problem(404,"NOT_FOUND");
            }
            if (!route.methods.contains(req.getMethod())) {
                throw new Problem(405,"INVALID_ARGUMENT");
            }
            var owner = authorize(req,route,trace);
            var parts = path.split("/");
            String key = parts.length > 5 ? parts[5] : null;
            Result result;
            if (req.getMethod().equals("GET")) {
                check(req.getContentLengthLong() <= 0 && req.getHeader("Transfer-Encoding") == null);
                if (mall && !route.anonymous() && reads.merge(owner,1,Integer::sum) > 20) {
                    throw new Problem(429,"RATE_LIMITED");
                }
                Object data = switch (route) {
                    case LIST, PUBLIC_LIST, HISTORY, WALLET -> {
                        for (var entry : req.getParameterMap().entrySet()) {
                            check(Set.of("cursor","kind","skuId").contains(entry.getKey()) && entry.getValue().length == 1);
                        }
                        yield queries.list(mall,owner,parts[4],req.getParameter("kind"),req.getParameter("skuId"),req.getParameter("cursor"));
                    }
                    default -> {
                        check(req.getQueryString() == null);
                        yield switch (route) {
                            case SINGLE, PUBLIC_SINGLE -> campaigns.get(key,mall,false);
                            case PROGRESS -> campaigns.progress(key);
                            case RECEIPT -> campaigns.receipt(owner,key,null);
                            case CLAIM -> queries.claim(owner,key);
                            case BENEFIT -> queries.benefit(owner,key);
                            default -> throw new Problem(404,"NOT_FOUND");
                        };
                    }
                };
                if (data == null) {
                    throw new Problem(404,"NOT_FOUND");
                }
                result = new Result(200,data);
            } else if (!writes && route != MarketingRoute.STOP) {
                throw new Problem(503,"MARKETING_UNAVAILABLE");
            } else if (mall) {
                check(route == MarketingRoute.CLAIM && req.getQueryString() == null && req.getContentLengthLong() <= 0
                        && req.getHeader("Transfer-Encoding") == null);
                result = claims.submit(owner,key,req.getRemoteAddr(),trace);
            } else {
                var action = switch (route) {
                    case LIST -> "CREATE";
                    case SINGLE -> "EDIT";
                    case PUBLISH, STOP -> route.name();
                    default -> throw new Problem(405,"INVALID_ARGUMENT");
                };
                result = campaigns.save(owner,action,key,input(req),trace,() -> {
                    if (authorize(req,route,trace) != owner) {
                        throw AdminTokens.invalid();
                    }
                });
            }
            return reply(result.status()).body(ApiResponse.success(result.data(),trace));
        } catch (Problem e) {
            return reply(e.status).body(new ApiResponse<>(e.getMessage(),"营销请求未完成",null,trace));
        } catch (OAuth2AuthenticationException e) {
            var f = AdminFailure.from(e,req.getHeader("Authorization") != null,mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
            var response = reply(f.status());
            if (f.challenge() != null) {
                response.header("WWW-Authenticate",f.challenge());
            }
            return response.body(ApiResponse.failure(f.error(),trace));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).error("营销失败 route={} trace={} cause={}",route,trace,e.getClass().getSimpleName());
            return reply(503).body(new ApiResponse<>("MARKETING_UNAVAILABLE","服务暂不可用",null,trace));
        }
    }

    private ResponseEntity.BodyBuilder reply(int status) {
        var result = ResponseEntity.status(status).header("Cache-Control","no-store");
        return status == 429 ? result.header("Retry-After","1") : result;
    }

    @Override
    public void close() {
        staff.close();
        buyers.close();
    }
}
