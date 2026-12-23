package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.ApiError;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import io.fluxcore.product.catalog.CatalogStore.Kind;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.CatalogRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Collections;

import static io.fluxcore.product.catalog.CatalogInput.*;
import static io.fluxcore.product.catalog.CatalogProblem.*;

/**
 * 按已登记的商品操作分发请求并返回无缓存的脱敏响应。
 *
 * <p>类型：class；源文件：CatalogController.java</p>
 * <p>创建时间：2026-12-18 17:24:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("product-local")
final class CatalogController {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CatalogController.class);
    private final CatalogService service;
    private final CatalogAccess access;
    private final ObjectMapper json;

    private final ProductSearch search;

    CatalogController(ProductSearch search, CatalogService service, CatalogAccess access, ObjectMapper json) {
        this.search = search;
        this.service = service;
        this.access = access;
        this.json = json;
    }

    @RequestMapping({"/api/mall/search/products", "/api/admin/categories", "/api/admin/categories/{id}", "/api/admin/brands",
            "/api/admin/brands/{id}", "/api/admin/products", "/api/admin/products/{id}",
            "/api/admin/products/{id}/status", "/api/mall/products", "/api/mall/products/{id}"})
    ResponseEntity<?> handle(HttpServletRequest request, @RequestAttribute(TraceId.KEY) String trace) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        var route = CatalogRoute.match(path);
        if (route == null) {
            return ResponseEntity.notFound().build();
        }
        var headers = Collections.list(request.getHeaders("Authorization"));
        var domain = route.mall() ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF;
        if (!route.methods.contains(method)) {
            return ResponseEntity.status(405).header("Allow", String.join(", ", route.methods))
                    .header("Cache-Control", "no-store").body(ApiResponse.failure(ApiError.INVALID_ARGUMENT, trace));
        }
        try {
            var actor = access.authorize(route, method, headers, trace);
            boolean read = method.equals("GET");
            if (read) {
                require(request.getContentLengthLong() <= 0 && request.getHeader("Transfer-Encoding") == null);
                if (route == CatalogRoute.PRODUCT || route == CatalogRoute.MALL_DETAIL) {
                    require(request.getQueryString() == null);
                }
            }
            JsonNode body = read ? null : readBody(request);
            Object data = switch (route) {
                case CATEGORIES, BRANDS -> {
                    var kind = route == CatalogRoute.CATEGORIES ? Kind.CATEGORY : Kind.BRAND;
                    yield read ? service.labels(kind, query(request.getParameterMap(), false))
                            : service.saveLabel(actor, kind, null, label(body, true));
                }
                case CATEGORY, BRAND -> service.saveLabel(actor,
                        route == CatalogRoute.CATEGORY ? Kind.CATEGORY : Kind.BRAND,
                        id(path.split("/")[4]), label(body, false));
                case PRODUCTS -> read ? service.products(query(request.getParameterMap(), false))
                        : service.create(actor, change(body, true));
                case PRODUCT -> read ? service.product(id(path.split("/")[4]))
                        : service.edit(actor, id(path.split("/")[4]), change(body, false));
                case STATUS -> service.publish(actor, id(path.split("/")[4]), status(body));
                case SEARCH -> {
                    try {
                        yield search.search(request.getParameterMap());
                    } catch (IllegalArgumentException invalidParams) {
                        throw CatalogProblem.invalid();
                    }
                }
                case MALL_LIST -> service.visible(query(request.getParameterMap(), true));
                case MALL_DETAIL -> service.detail(id(path.split("/")[4]));
            };
            int status = method.equals("POST") ? 201 : 200;
            return reply(status, ApiResponse.success(data, trace));
        } catch (OAuth2AuthenticationException e) {
            var failure = AdminFailure.from(e, !headers.isEmpty(), domain);
            LOG.info("traceId={} operation={} result={}", trace, route, failure.status());
            var result = ResponseEntity.status(failure.status()).header("Cache-Control", "no-store");
            if (failure.challenge() != null) {
                result.header("WWW-Authenticate", failure.challenge());
            }
            return result.body(ApiResponse.failure(failure.error(), trace));
        } catch (CatalogProblem problem) {
            return reply(problem.status, new ApiResponse<>(problem.code, problem.getMessage(), null, trace));
        } catch (DuplicateKeyException e) {
            var problem = conflict();
            return reply(problem.status, new ApiResponse<>(problem.code, problem.getMessage(), null, trace));
        } catch (DataAccessException | TransactionException e) {
            LOG.warn("traceId={} operation={} failure={}", trace, route, e.getClass().getSimpleName());
            return reply(503, ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE, trace));
        } catch (RuntimeException e) {
            LOG.error("traceId={} operation={} failure={}", trace, route, e.getClass().getSimpleName());
            if (route == CatalogRoute.SEARCH && e instanceof IllegalStateException) {
                return reply(503, ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE, trace));
            }
            return reply(500, ApiResponse.failure(ApiError.INTERNAL_ERROR, trace));
        }
    }

    private ResponseEntity<?> reply(int status, ApiResponse<?> body) {
        LOG.info("traceId={} result={} code={}", body.traceId(), status, body.code());
        return ResponseEntity.status(status).header("Cache-Control", "no-store").body(body);
    }

    private JsonNode readBody(HttpServletRequest request) {
        require(request.getQueryString() == null && request.getContentType() != null);
        try {
            require(MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(request.getContentType())));
            return json.readTree(request.getInputStream());
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }
}
