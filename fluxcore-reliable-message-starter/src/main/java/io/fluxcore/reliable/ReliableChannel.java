package io.fluxcore.reliable;

import java.util.*;
import java.util.function.Consumer;

import org.apache.rocketmq.acl.common.*;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.*;
import org.apache.rocketmq.client.producer.*;
import org.apache.rocketmq.common.message.Message;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.LoggerFactory;

/**
 * 使用租约分批投递事务消息，在业务回调提交后确认消费。
 *
 * <p>类型：class；源文件：ReliableChannel.java</p>
 * <p>创建时间：2026-12-20 21:36:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
public final class ReliableChannel implements AutoCloseable {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(ReliableChannel.class);
    private static final int[] BACKOFF = {1, 5, 30, 120, 300};
    private final DefaultMQProducer producer;
    private final DefaultMQPushConsumer consumer;
    private final boolean inventory;
    private final String outgoing, table, selector;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    record Delivery(String id, String lease, int attempts, String order, String type, String body) {
    }

    public ReliableChannel(JdbcTemplate db, TransactionTemplate tx, boolean inventory, String prefix, int port,
                           String key, String secret, Consumer<byte[]> receive) throws Exception {
        this(db, tx, inventory ? Lane.INVENTORY : Lane.ORDER_STOCK, prefix, port, key, secret, receive);
    }

    public enum Lane { INVENTORY, ORDER_STOCK, ORDER_PAYMENT, PAYMENT, GRANT, MARKETING, ORDER_BENEFIT, ORDER_REFUND, PAYMENT_REFUND, ORDER_RESTOCK, INVENTORY_RESTOCK }

    public ReliableChannel(JdbcTemplate db, TransactionTemplate tx, Lane lane, String prefix, int port,
                           String key, String secret, Consumer<byte[]> receive) throws Exception {
        if (!prefix.matches("fc(_[a-z0-9]+)?")) {
            throw new IllegalArgumentException("消息环境标识无效");
        }
        this.db = db;
        this.tx = tx;
        inventory = lane == Lane.INVENTORY;
        boolean payment = lane == Lane.PAYMENT || lane == Lane.ORDER_PAYMENT;
        boolean benefit = lane == Lane.ORDER_BENEFIT || lane == Lane.MARKETING;
        boolean refund = lane == Lane.ORDER_REFUND || lane == Lane.PAYMENT_REFUND;
        boolean restock = lane == Lane.ORDER_RESTOCK || lane == Lane.INVENTORY_RESTOCK;
        boolean reply = lane == Lane.PAYMENT_REFUND || lane == Lane.INVENTORY_RESTOCK || inventory || lane == Lane.PAYMENT || lane == Lane.MARKETING;
        table = refund || restock ? "after_sale_outbox" : lane == Lane.GRANT || lane == Lane.MARKETING ? "marketing_outbox" : inventory ? "inventory_delivery" : reply ? "payment_outbox" : "order_outbox";
        selector = switch (lane) {
            case ORDER_REFUND -> " AND event_type='RefundPayment'";
            case PAYMENT_REFUND -> " AND event_type IN ('PaymentRefunded','RefundConflict')";
            case ORDER_RESTOCK -> " AND event_type='RestockOrder'";
            case INVENTORY_RESTOCK -> " AND event_type IN ('OrderRestocked','RestockConflict')";
            case GRANT -> " AND event_type='GrantBenefit'";
            case MARKETING -> " AND event_type IN ('BenefitHeld','BenefitRejected','BenefitReleased','BenefitRedeemed')";
            case ORDER_BENEFIT -> " AND event_type IN ('HoldBenefit','ReleaseBenefit','RedeemBenefit')";
            case ORDER_STOCK -> " AND event_type IN ('ReserveInventory','ReleaseInventory','ConfirmInventory')";
            case ORDER_PAYMENT -> " AND event_type IN ('StartPayment','ClosePayment')";
            default -> "";
        };
        String command = prefix + (payment ? "_order_payment_cmd_v1" : "_order_stock_cmd_v1");
        String result = prefix + (payment ? "_payment_order_result_v1" : "_inventory_order_result_v1");
        if (refund || restock) {
            String topic = prefix + (refund ? "_refund" : "_restock");
            command = topic + "_cmd_v1";
            result = topic + "_result_v1";
        } else if (benefit) {
            command = prefix + "_order_benefit_cmd_v1";
            result = prefix + "_benefit_order_result_v1";
        } else if (lane == Lane.GRANT) {
            command = result = prefix + "_marketing_grant_v1";
        }
        outgoing = reply ? result : command;
        String group = prefix + switch (lane) {
            case ORDER_REFUND -> "_order_refund_v1";
            case ORDER_RESTOCK -> "_order_restock_v1";
            case PAYMENT_REFUND -> "_payment_refund_v1";
            case INVENTORY_RESTOCK -> "_inventory_restock_v1";
            case INVENTORY -> "_inventory_order_v1";
            case ORDER_STOCK -> "_order_stock_v1";
            case ORDER_PAYMENT -> "_order_payment_v1";
            case PAYMENT -> "_payment_order_v1";
            case GRANT -> "_marketing_grant_v1_c";
            case MARKETING -> "_marketing_order_v1";
            case ORDER_BENEFIT -> "_order_benefit_v1";
        };
        var hook = new AclClientRPCHook(new SessionCredentials(key, secret));
        producer = new DefaultMQProducer(group + "_producer", hook);
        producer.setNamesrvAddr("127.0.0.1:" + port);
        MqClientIdentity.assign(producer, group + "_sender");
        producer.setRetryTimesWhenSendFailed(0);
        consumer = new DefaultMQPushConsumer(group, hook, new org.apache.rocketmq.client.consumer.rebalance.AllocateMessageQueueAveragely());
        consumer.setNamesrvAddr("127.0.0.1:" + port);
        MqClientIdentity.assign(consumer, group + "_receiver");
        consumer.setConsumeFromWhere(org.apache.rocketmq.common.consumer.ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(5);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeThreadMin(2);
        consumer.setConsumeThreadMax(4);
        consumer.subscribe(reply ? command : result, "*");
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            for (var msg : messages) {
                try {
                    receive.accept(msg.getBody());
                } catch (RuntimeException error) {
                    LOG.error("consume group={} id={} attempt={} failure={}", group, msg.getMsgId(),
                            msg.getReconsumeTimes(), error.getClass().getSimpleName());
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        try {
            producer.start();
            consumer.start();
        } catch (Exception e) {
            close();
            throw e;
        }
    }

    private Delivery claim() {
        return tx.execute(status -> {
            var ids = db.queryForList("SELECT event_id FROM " + table +
                    " WHERE status='PENDING' AND due_at<=UTC_TIMESTAMP(6)" + selector + " ORDER BY due_at,event_id LIMIT 1 FOR UPDATE SKIP LOCKED", String.class);
            if (ids.isEmpty()) {
                return null;
            }
            String id = ids.getFirst(), lease = UUID.randomUUID().toString();
            String fields = inventory ? "d.attempts,o.aggregate_id,o.event_type,o.envelope FROM inventory_delivery d JOIN inventory_outbox o ON d.event_id=o.event_id WHERE d.event_id=?" :
                    "attempts," + (table.equals("after_sale_outbox") ? "case_no" : table.equals("marketing_outbox") ? "aggregate_id" : "order_no") + ",event_type,envelope FROM " + table + " WHERE event_id=?";
            Delivery item = db.queryForObject("SELECT " + fields, (rs, n) -> new Delivery(id, lease, rs.getInt(1) + 1,
                    rs.getString(2), rs.getString(3), rs.getString(4)), id);
            db.update("UPDATE " + table + " SET attempts=attempts+1,lease_id=?,due_at=UTC_TIMESTAMP(6)+INTERVAL 30 SECOND WHERE event_id=?", lease, id);
            return item;
        });
    }

    public void publish() {
        for (int i = 0; i < 50; i++) {
            var item = claim();
            if (item == null) {
                return;
            }
            if (item.attempts > 6) {
                finish(item, "LEASE_EXHAUSTED");
                continue;
            }
            String failure = null;
            try {
                var msg = new Message(outgoing, item.type, item.order, item.body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var result = producer.send(msg, 2500);
                if (result.getSendStatus() != SendStatus.SEND_OK) {
                    failure = result.getSendStatus().name();
                }
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                failure = e.getClass().getSimpleName();
            }
            finish(item, failure);
            if (failure != null) {
                return;
            }
        }
    }

    private void finish(Delivery d, String error) {
        String state = error == null ? "SENT" : d.attempts >= 6 ? "DEAD" : "PENDING";
        int delay = state.equals("PENDING") ? (table.equals("after_sale_outbox") ? 1 << (d.attempts - 1) : BACKOFF[d.attempts - 1]) : 0;
        if (error != null) {
            LOG.error("delivery={} attempt={} state={} error={}", d.id, d.attempts, state, error);
        }
        tx.executeWithoutResult(t -> {
            int n = db.update("UPDATE " + table + " SET status=?,last_error=?,lease_id=NULL,due_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)) WHERE event_id=? AND lease_id=?",
                    state, error, delay, d.id, d.lease);
            if (n == 1 && inventory && !state.equals("PENDING")) {
                db.update("UPDATE inventory_outbox SET status=? WHERE event_id=?", state, d.id);
            }
        });
    }

    @Override
    public void close() {
        consumer.shutdown();
        producer.shutdown();
    }
}
