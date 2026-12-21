package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.common.ApiError;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import io.fluxcore.user.staff.StaffMapper.Person;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Set;

import static io.fluxcore.user.api.admin.StaffProblem.invalid;
import static io.fluxcore.user.api.admin.StaffService.*;

/**
 * 校验后台人员请求并限制各操作可写入的字段。
 *
 * <p>类型：class；源文件：StaffController.java</p>
 * <p>创建时间：2026-12-18 14:34:38</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("staff-local")
@RequestMapping("/api/admin/staff")
final class StaffController {
    private final StaffService service;

    StaffController(StaffService service) {
        this.service = service;
    }

    private Actor actor(Authentication auth) {
        return new Actor(Long.parseLong(((AdminIdentity) auth.getPrincipal()).id()), (Long) auth.getDetails());
    }

    @GetMapping
    ResponseEntity<ApiResponse<Page>> list(Authentication auth, @RequestParam MultiValueMap<String, String> params,
                                           @RequestAttribute(TraceId.KEY) String trace) {
        if (!Set.of("login", "page", "size").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1)) {
            throw invalid();
        }
        int page = params.containsKey("page") ? number(params.getFirst("page")) : 1;
        int size = params.containsKey("size") ? number(params.getFirst("size")) : 20;
        if (size > 50) {
            throw invalid();
        }
        String filter = params.containsKey("login") ? login(params.getFirst("login")) : null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(service.list(actor(auth), filter, page, size), trace));
    }

    @PostMapping(consumes = "application/json")
    ResponseEntity<ApiResponse<Person>> create(Authentication auth, @RequestBody JsonNode body,
                                              @RequestAttribute(TraceId.KEY) String trace) {
        if (!body.isObject() || body.size() != (body.has("role") ? 4 : 3)) {
            throw invalid();
        }
        String role = body.has("role") ? role(body) : "READ_ONLY";
        var person = service.create(actor(auth), login(text(body, "login")), displayName(body),
                text(body, "initialPassword"), role, trace);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(ApiResponse.success(person, trace));
    }

    @PutMapping(value = "/{id}/{operation:profile|role|status}", consumes = "application/json")
    ResponseEntity<ApiResponse<Person>> change(Authentication auth, @PathVariable String id,
                                              @PathVariable String operation, @RequestBody JsonNode body,
                                              @RequestAttribute(TraceId.KEY) String trace) {
        var version = body.path("rowVersion");
        if (!id.matches("[1-9][0-9]{0,18}") || body.size() != 2 || !version.isIntegralNumber()
                || !version.canConvertToLong() || version.longValue() < 0 || version.longValue() > MAX_VERSION) {
            throw invalid();
        }
        Field field = Field.valueOf(operation.toUpperCase(Locale.ROOT));
        String value = switch (field) {
            case PROFILE -> displayName(body);
            case ROLE -> role(body);
            case STATUS -> {
                if (!body.path("enabled").isBoolean()) {
                    throw invalid();
                }
                yield body.get("enabled").asText();
            }
        };
        var person = service.change(actor(auth), Long.parseLong(id), version.longValue(), field, value, trace);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(person, trace));
    }

    private int number(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,9}")) {
            throw invalid();
        }
        return Integer.parseInt(value);
    }

    private String text(JsonNode body, String field) {
        String value = body.path(field).textValue();
        if (value == null || !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw invalid();
        }
        return value;
    }

    private String login(String value) {
        if (value == null || !value.strip().matches("[A-Za-z0-9_-]{3,64}")) {
            throw invalid();
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private String displayName(JsonNode body) {
        String name = text(body, "displayName").strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 64) {
            throw invalid();
        }
        return name;
    }

    private String role(JsonNode body) {
        String role = text(body, "role");
        if (!Set.of("ADMIN", "READ_ONLY").contains(role)) {
            throw invalid();
        }
        return role;
    }

    @ExceptionHandler(NumberFormatException.class)
    ResponseEntity<ApiResponse<Void>> overflow(@RequestAttribute(TraceId.KEY) String trace) {
        return problem(invalid(), trace);
    }

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class,
            CannotCreateTransactionException.class})
    ResponseEntity<ApiResponse<Void>> unavailable(@RequestAttribute(TraceId.KEY) String trace) {
        return problem(new StaffProblem(503, ApiError.DEPENDENCY_UNAVAILABLE), trace);
    }

    @ExceptionHandler(StaffProblem.class)
    ResponseEntity<ApiResponse<Void>> problem(StaffProblem error, @RequestAttribute(TraceId.KEY) String trace) {
        var response = ResponseEntity.status(error.status).cacheControl(CacheControl.noStore());
        if (error.status == 401) {
            response.header("WWW-Authenticate", "Bearer error=\"invalid_token\"");
        }
        return response.body(new ApiResponse<>(error.code, error.getMessage(), null, trace));
    }
}
