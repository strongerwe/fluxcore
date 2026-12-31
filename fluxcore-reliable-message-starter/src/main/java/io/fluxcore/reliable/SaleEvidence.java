package io.fluxcore.reliable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 读取本域售后消息元数据并核实内部查询凭据，不返回消息正文。
 *
 * <p>类型：class；源文件：SaleEvidence.java</p>
 * <p>创建时间：2026-12-31 22:14:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
public final class SaleEvidence {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private SaleEvidence() {}

    public static String key(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException("Missing independent evidence credential");
        }
        return value;
    }

    public static boolean authorized(String key, List<String> headers) {
        return headers.size() == 1 && MessageDigest.isEqual(("Bearer " + key(key)).getBytes(StandardCharsets.UTF_8),
                headers.getFirst().getBytes(StandardCharsets.UTF_8));
    }

    public static Map<String,Object> messages(JdbcTemplate db, String sale) {
        var evidence = new LinkedHashMap<String,Object>();
        evidence.put("caseNo",sale);
        evidence.put("checkedAt",Instant.now().toString());
        String fields = """
                e.event_id eventId,e.command_id commandId,e.event_type eventType,e.status,
                HEX(e.digest) digest,EXISTS(SELECT 1 FROM after_sale_conflict c WHERE c.event_id=e.event_id) conflict
                """;
        var sent = db.queryForList("SELECT " + fields + """
                ,CAST(e.envelope AS CHAR CHARACTER SET utf8mb4) wire,e.attempts,IF(e.last_error IS NULL,'','SEND_ERROR') errorCode
                FROM after_sale_outbox e WHERE e.case_no=? ORDER BY e.event_type
                """,sale);
        // MySQL JSON 会重排键。收件摘要基于发送器从数据库读出的 JSON，不能直接比较入库前的摘要。
        for (var event : sent) {
            try {
                var body = JSON.readTree(event.remove("wire").toString());
                event.put("digest",java.util.HexFormat.of().withUpperCase().formatHex(SaleEvents.hash(body)));
                if (!sale.equals(body.path("aggregateId").asText())
                        || !event.get("eventId").equals(body.path("eventId").asText())
                        || !event.get("commandId").equals(body.path("commandId").asText())
                        || !event.get("eventType").equals(body.path("eventType").asText())) {
                    event.put("conflict",1);
                }
            } catch (java.io.IOException ex) {
                throw new IllegalStateException("Invalid evidence envelope",ex);
            }
        }
        evidence.put("sent",sent);
        evidence.put("received",db.queryForList("SELECT " + fields + """
                FROM after_sale_inbox e WHERE e.case_no=? ORDER BY e.event_type LIMIT 5
                """,sale));
        return evidence;
    }
}
