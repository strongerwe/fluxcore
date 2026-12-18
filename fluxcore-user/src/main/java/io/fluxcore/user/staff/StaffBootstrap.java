package io.fluxcore.user.staff;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Properties;
import java.util.UUID;

/**
 * 通过独立本机连接互斥引导首个测试管理员并原子记录审计。
 *
 * <p>类型：class；源文件：StaffBootstrap.java</p>
 * <p>创建时间：2026-12-18 12:55:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public final class StaffBootstrap {
    private static final String URL = "jdbc:mysql://127.0.0.1:3306/fluxcore_user"
            + "?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";

    private StaffBootstrap() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !"--initialize-local".equals(args[0])) {
            throw new IllegalArgumentException("需要 --initialize-local 和私有连接配置路径");
        }
        var settings = new Properties();
        try (var in = Files.newInputStream(Path.of(args[1]))) {
            settings.load(in);
        }
        String password = System.console() == null
                ? new BufferedReader(new InputStreamReader(System.in)).readLine()
                : new String(System.console().readPassword("初始管理员随机口令："));
        if (password == null || !password.matches("[a-f0-9]{64}") || password.chars().distinct().count() < 8) {
            throw new IllegalArgumentException("请使用安全随机生成的 32 字节十六进制口令");
        }
        String hash = StaffPasswords.hash(password);
        try (Connection db = DriverManager.getConnection(URL, settings.getProperty("spring.datasource.username"),
                settings.getProperty("spring.datasource.password"))) {
            initialize(db, hash);
        }
        System.out.println("已创建本地管理员及系统审计");
    }

    static void initialize(Connection db, String hash) throws SQLException {
        try (var lock = db.createStatement();
             var result = lock.executeQuery("SELECT GET_LOCK('fluxcore_user.bootstrap', 5)")) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new IllegalStateException("无法获得初始化锁");
            }
        }
        try {
            db.setAutoCommit(false);
            try (var check = db.createStatement();
                 var rows = check.executeQuery("SELECT EXISTS(SELECT 1 FROM staff_account)"
                         + " OR EXISTS(SELECT 1 FROM staff_audit)")) {
                if (!rows.next() || rows.getBoolean(1)) {
                    throw new IllegalStateException("已有账号或审计，拒绝重复引导");
                }
            }
            insertAdmin(db, hash);
            db.commit();
        } catch (SQLException | RuntimeException failure) {
            db.rollback();
            throw failure;
        } finally {
            try (var release = db.createStatement()) {
                release.execute("SELECT RELEASE_LOCK('fluxcore_user.bootstrap')");
            }
        }
    }

    private static void insertAdmin(Connection db, String hash) throws SQLException {
        var now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        try (var account = db.prepareStatement("""
                INSERT INTO staff_account(login,display_name,password_hash,role_code,created_at,updated_at)
                VALUES ('local_admin','本地管理员',?,'ADMIN',?,?)
                """, Statement.RETURN_GENERATED_KEYS);
             var audit = db.prepareStatement("""
                INSERT INTO staff_audit(target_id,action,after_state,trace_id,created_at)
                VALUES (?,'BOOTSTRAP','{"role":"ADMIN","enabled":true,"rowVersion":0}',?,?)
                """)) {
            account.setString(1, hash);
            account.setObject(2, now);
            account.setObject(3, now);
            if (account.executeUpdate() != 1) {
                throw new SQLException("管理员写入失败");
            }
            try (var keys = account.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未获取管理员主键");
                }
                audit.setLong(1, keys.getLong(1));
            }
            audit.setString(2, UUID.randomUUID().toString());
            audit.setObject(3, now);
            if (audit.executeUpdate() != 1) {
                throw new SQLException("引导审计写入失败");
            }
        }
    }
}
