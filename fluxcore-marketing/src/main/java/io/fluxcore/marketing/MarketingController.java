package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.*;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.context.request.async.DeferredResult;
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
    private final GrantMessages messages;
    private final Environment environment;
    private final MarketingQueries queries;
    private final boolean writes;
    private final FlashReview review;
    private final Map<Long,Integer> reads = new ConcurrentHashMap<>();

    MarketingController(ObjectMapper json, Campaigns campaigns, Claims claims, MarketingQueries queries, ClaimGate gate, Environment env, GrantMessages messages) {
        super(json);
        this.messages = messages;
        environment = env;
        this.campaigns = campaigns;
        this.claims = claims;
        this.queries = queries;
        review = env.getProperty("fluxcore.marketing.flash-review.enabled",Boolean.class,false)
                ? new FlashReview(queries,gate) : null;
        writes = env.getProperty("fluxcore.marketing.writes",Boolean.class,true);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedRate=1000)
    void resetLimits() {
        reads.clear();
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=60000)
    void reportReview() {
        if (review != null) {
            review.report();
        }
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
    Object admin(HttpServletRequest req) {
        return handleMarketing(req,false);
    }

    @RequestMapping("/api/mall/marketing/**")
    Object mall(HttpServletRequest req) {
        return handleMarketing(req,true);
    }

    private Object handleMarketing(HttpServletRequest req, boolean mall) {
        String path = req.getRequestURI(), trace = (String)req.getAttribute(TraceId.KEY);
        var route = MarketingRoute.match(path);
        try {
            if (route == null || route.mall != mall || !route.enabled(environment)) {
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
                    case MESSAGES -> messages.list(req.getParameterMap());
                    case LIST, PUBLIC_LIST, HISTORY, WALLET -> {
                        for (var entry : req.getParameterMap().entrySet()) {
                            check(Set.of("cursor","kind","skuId").contains(entry.getKey()) && entry.getValue().length == 1);
                        }
                        yield queries.list(mall,owner,parts[4],req.getParameter("kind"),req.getParameter("skuId"),req.getParameter("cursor"));
                    }
                    default -> {
                        check(req.getQueryString() == null);
                        yield switch (route) {
                            case MESSAGE -> messages.detail(key);
                            case DECISION -> messages.receipt(owner,key);
                            case SINGLE, PUBLIC_SINGLE -> campaigns.get(key,mall,false);
                            case PROGRESS -> campaigns.progress(key);
                            case RECEIPT -> campaigns.receipt(owner,key,null);
                            case CLAIM -> queries.claim(owner,key);
                            case FEEDBACK -> queries.feedback(owner,key);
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
            } else if (route == MarketingRoute.REQUEUE) {
                result = messages.requeue(owner,key,input(req),trace,() -> {
                    if (authorize(req,route,trace) != owner) {
                        throw AdminTokens.invalid();
                    }
                });
            } else if (mall) {
                check(route == MarketingRoute.CLAIM && req.getQueryString() == null && req.getContentLengthLong() <= 0
                        && req.getHeader("Transfer-Encoding") == null);
                if (review != null) {
                    return submitReviewed(owner,key,req.getRemoteAddr(),trace);
                }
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
            if (route != null && route.intervention()) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("grant route={} trace={} rejected={}",route,trace,e.getMessage());
            }
            return reply(e.status).body(new ApiResponse<>(e.getMessage(),"营销请求未完成",null,trace));
        } catch (OAuth2AuthenticationException e) {
            if (route != null && route.intervention()) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("grant route={} trace={} rejected={}",route,trace,"ACCESS_DENIED");
            }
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

    private DeferredResult<ResponseEntity<?>> submitReviewed(long owner,String key,String ip,String trace) {
        var future = claims.submitAsync(owner,key,ip,trace,review);
        var deferred = new DeferredResult<ResponseEntity<?>>(1000L);
        deferred.onCompletion(() -> future.cancel(false));
        deferred.onTimeout(() -> future.cancel(false));
        deferred.onError(error -> future.cancel(false));
        future.whenComplete((value,error) -> {
            if (error == null) {
                deferred.setResult(reply(value.status()).body(ApiResponse.success(value.data(),trace)));
            } else {
                var problem = error instanceof Problem p ? p : new Problem(503,"CLAIM_UNKNOWN");
                deferred.setResult(reply(problem.status).body(
                        new ApiResponse<>(problem.getMessage(),"营销请求未完成",null,trace)));
            }
        });
        return deferred;
    }

    private ResponseEntity.BodyBuilder reply(int status) {
        var result = ResponseEntity.status(status).header("Cache-Control","no-store");
        return status == 429 ? result.header("Retry-After","1") : result;
    }

    @Override
    public void close() {
        if (review != null) {
            review.close();
        }
        staff.close();
        buyers.close();
    }
}
