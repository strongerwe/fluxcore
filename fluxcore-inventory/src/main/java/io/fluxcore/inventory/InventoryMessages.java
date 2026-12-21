package io.fluxcore.inventory;

import io.fluxcore.reliable.ReliableChannel;
import com.fasterxml.jackson.databind.*;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.env.Environment;

import java.util.*;

import static io.fluxcore.inventory.ReservationService.*;

/**
 * 接收订单预占与释放命令，仅登记当前事务新建的库存结果事件。
 *
 * <p>类型：class；源文件：InventoryMessages.java</p>
 * <p>创建时间：2026-12-20 21:36:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Configuration(proxyBeanMethods = false)
@Profile("inventory-local & order-local")
@EnableScheduling
class InventoryMessages implements AutoCloseable {
    private final ReliableChannel channel;

    InventoryMessages(Ledger ledger, ReservationService reservations, TransactionTemplate tx, Environment env, ObjectMapper json) throws Exception {
        channel = new ReliableChannel(ledger.db, tx, true, env.getProperty("fluxcore.mq.prefix", "fc"),
                env.getProperty("fluxcore.mq.port", Integer.class, 9876),
                env.getRequiredProperty("fluxcore.mq.key"), env.getRequiredProperty("fluxcore.mq.secret"), bytes -> {
            JsonNode event;
            try {
                event = json.readTree(bytes);
            } catch (java.io.IOException error) {
                throw new IllegalArgumentException("消息格式错误");
            }
            var payload = event.path("payload");
            var action = switch (event.path("eventType").asText()) {
                case "ReserveInventory" -> Action.RESERVE;
                case "ConfirmInventory" -> Action.CONFIRM;
                case "ReleaseInventory" -> Action.RELEASE;
                default -> throw new IllegalArgumentException("命令类型错误");
            };
            var command = decode(event, payload, action);
            tx.executeWithoutResult(t -> {
                var result = reservations.execute(command, event.get("traceId").asText(), true);
                if (result.result().equals("CONFLICT")) {
                    io.fluxcore.reliable.MessageConflict.record(ledger.db, event.toString(), event.path("eventId").asText(),
                            event.path("aggregateId").asText(), event.path("traceId").asText(), "STOCK_TERMINAL_CONFLICT");
                }
                // 已提交的命令有回执；仅通过本次执行的事件回调登记投递。
            });
        });
    }

    static Command decode(JsonNode event, JsonNode payload, Action action) {
        String no = event.path("aggregateId").asText(), id = event.path("eventId").asText();
        if (!no.matches("FC[A-F0-9]{32}") || !no.equals(payload.path("orderId").asText())
                || !id.equals(payload.path("commandId").asText()) || event.path("schemaVersion").asInt() != 1
                || !event.path("traceId").asText().matches("[a-zA-Z0-9_-]{1,64}")
                || !payload.path("lines").isArray() || payload.path("lines").size() > 20) {
            throw new IllegalArgumentException("命令字段错误");
        }
        var lines = new ArrayList<Line>();
        for (var l : payload.get("lines")) {
            var sku = l.path("skuId");
            var q = l.path("quantity");
            if (!sku.isIntegralNumber() || !sku.canConvertToLong() || !q.isIntegralNumber() || !q.canConvertToInt() || q.intValue() > 99) {
                throw new IllegalArgumentException("明细错误");
            }
            lines.add(new Line(sku.longValue(), q.intValue()));
        }
        return new Command(UUID.fromString(id), no, action, lines);
    }

    @Scheduled(fixedDelay = 300)
    void publish() {
        channel.publish();
    }

    @Override
    public void close() {
        channel.close();
    }
}
