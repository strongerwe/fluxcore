package io.fluxcore.user.customer;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 维护当前消费者的地址簿及唯一默认地址，串行检查本人集合版本。
 *
 * <p>类型：class；源文件：AddressController.java</p>
 * <p>创建时间：2026-12-20 21:10:05</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@RestController
@Profile("staff-local & mall-local & address-local")
final class AddressController extends PrivateEndpoint {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    AddressController(ObjectMapper json, JdbcTemplate db, TransactionTemplate tx) {
        super(json);
        this.db = db;
        this.tx = tx;
    }

    @RequestMapping({"/api/mall/addresses", "/api/mall/addresses/**"})
    ResponseEntity<?> addresses(HttpServletRequest req, Authentication auth) {
        return handle(req, false, () -> {
            var customer = (MallAuthentication.ProfileData) auth.getPrincipal();
            long owner = Long.parseLong(customer.id());
            var body = input(req);
            if (body == null) {
                return list(owner);
            }
            long version = number(body.path("version").textValue(), true);
            var route = MallRoute.match(req.getRequestURI());
            boolean create = route == MallRoute.BOOK;
            long id = create ? 0 : number(req.getRequestURI().split("/")[4], false);
            boolean delete = "DELETE".equals(req.getMethod());
            Fields fields = delete || route == MallRoute.DEFAULT ? null : Fields.parse(body, create);
            if (fields == null) {
                check(body.size() == 1);
            }
            return tx.execute(status -> write(owner, (Long) auth.getDetails(), version, id, fields,
                    delete, body.path("makeDefault").asBoolean()));
        });
    }

    private record Fields(String recipient, String phone, String province, String city, String district, String detail) {
        static Fields parse(JsonNode b, boolean create) {
            check(b.size() == (create ? 8 : 7) && (!create || b.path("makeDefault").isBoolean()));
            String phone = field(b, "phone", 40).replace(" ", "").replace("-", "");
            check(phone.matches("1[3-9][0-9]{9}"));
            return new Fields(field(b,"recipient",40), phone, field(b,"province",40),
                    field(b,"city",40), field(b,"district",40), field(b,"detail",160));
        }

        static String field(JsonNode b, String name, int limit) {
            String raw = b.path(name).textValue();
            check(raw != null && !raw.isBlank() && raw.codePoints().noneMatch(Character::isISOControl));
            String value = raw.strip();
            check(value.codePointCount(0, value.length()) <= limit);
            return value;
        }
    }

    private Object list(long owner) {
        // 单条查询保证版本、默认指针和地址内容来自相同快照。
        return db.query("""
                SELECT b.version, b.default_id, a.* FROM address_book b
                LEFT JOIN shipping_address a ON a.customer_id=b.customer_id
                WHERE b.customer_id=? ORDER BY (a.id=b.default_id) DESC, a.id
                """, rs -> {
            var items = new ArrayList<>();
            String version = "0";
            while (rs.next()) {
                version = rs.getString("version");
                if (rs.getString("id") != null) {
                    items.add(Map.of(
                            "id", rs.getString("id"), "isDefault", rs.getLong("id")==rs.getLong("default_id"),
                            "recipient", rs.getString("recipient"), "phone", rs.getString("phone"),
                            "province", rs.getString("province"), "city", rs.getString("city"),
                            "district", rs.getString("district"), "detail", rs.getString("detail")));
                }
            }
            return Map.of("version", version, "items", items);
        }, owner);
    }

    private Object write(long owner, long session, long version, long id, Fields f, boolean delete, boolean makeDefault) {
        db.update("INSERT INTO address_book(customer_id) VALUES(?) ON DUPLICATE KEY UPDATE version=version", owner);
        var book = db.queryForMap("SELECT version,default_id FROM address_book WHERE customer_id=? FOR UPDATE",owner);
        if (((Number) book.get("version")).longValue() != version) {
            throw new Problem(409,"VERSION_CONFLICT");
        }
        Long primary = (Long) book.get("default_id");
        var ids = db.queryForList("SELECT id FROM shipping_address WHERE customer_id=? ORDER BY id FOR UPDATE",Long.class,owner);
        if (id == 0) {
            if (ids.size() >= 20) {
                throw new Problem(409,"LIMIT_EXCEEDED");
            }
            db.update("""
                    INSERT INTO shipping_address(customer_id,recipient,phone,province,city,district,detail,created_at,updated_at)
                    VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """,owner,f.recipient,f.phone,f.province,f.city,f.district,f.detail);
            if (primary == null || makeDefault) {
                primary = db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
            }
        } else {
            if (!ids.contains(id)) {
                throw new Problem(404,"NOT_FOUND");
            }
            if (delete) {
                if (db.update("DELETE FROM shipping_address WHERE customer_id=? AND id=?",owner,id)!=1) {
                    throw new Problem(409,"VERSION_CONFLICT");
                }
                if (Objects.equals(primary,id)) {
                    primary = ids.stream().filter(a -> a != id).findFirst().orElse(null);
                }
            } else if (f == null) {
                primary = id;
            } else {
                db.update("""
                        UPDATE shipping_address SET recipient=?,phone=?,province=?,city=?,district=?,detail=?,updated_at=UTC_TIMESTAMP(3)
                        WHERE customer_id=? AND id=?
                        """,f.recipient,f.phone,f.province,f.city,f.district,f.detail,owner,id);
            }
        }
        if (db.queryForList("SELECT id FROM customer_account WHERE id=? AND enabled=1 AND session_version=? FOR SHARE",
                Long.class,owner,session).isEmpty()) {
            throw AdminTokens.invalid();
        }
        if (db.update("UPDATE address_book SET version=version+1,default_id=? WHERE customer_id=? AND version=?",
                primary,owner,version)!=1) {
            throw new Problem(409,"VERSION_CONFLICT");
        }
        return Map.of("version", Long.toString(version+1));
    }
}
