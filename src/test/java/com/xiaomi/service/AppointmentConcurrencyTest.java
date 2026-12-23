package com.xiaomi.service;

import com.xiaomi.infra.Config;
import com.xiaomi.infra.DataSourceFactory;
import com.xiaomi.model.AppointmentView;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规格 §11.5 并发与幂等集成测试（连本机 MySQL mi_service_desk）。
 * - 200 线程抢 10 个时段：断言 booked <= capacity、预约数 = 容量、无重复。
 * - 同一 Idempotency-Key 重复提交 10 次：断言只有 1 单。
 * 测试使用临时顾客账号（username 前缀 conc，request_id 前缀 CONC-），结束时删除临时预约/临时账号并回滚
 * store_slot.booked；不改动既有数据。复核命令：
 * JAVA_HOME=D:/soft/Java/jdk-21 mvn -o -Dtest=AppointmentConcurrencyTest test
 */
class AppointmentConcurrencyTest {

    private static final long STORE_ID = 3L;
    /** 系统与软件 30 分钟，只占用 1 个 30 分钟时段。 */
    private static final long SERVICE_ID = 3L;
    private static final int CONCURRENCY = 200;
    private static final int SLOT_COUNT = 10;
    private static final int CAPACITY_PER_SLOT = 4;
    private static final String KEY_PREFIX = "CONC-";
    private static final String USER_PREFIX = "conc";

    private static DataSource dataSource;
    private static AppointmentService service;
    private static LocalDate testDate;
    private static final List<Long> userIds = new ArrayList<>();
    private static final List<LocalDateTime> touchedSlots = new ArrayList<>();

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = DataSourceFactory.create(new Config());
        service = new AppointmentServiceImpl(dataSource);
        // 先清理历史上可能残留的测试数据
        cleanup();
        testDate = nextOpenDate(LocalDate.now());
        ensureSlots(testDate, SLOT_COUNT);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "INSERT INTO user (username, password_hash, display_name, role, active) VALUES (?, 'x', ?, 'CUSTOMER', 1)",
                     Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < CONCURRENCY + 1; i++) {
                ps.setString(1, USER_PREFIX + i);
                ps.setString(2, "并发测试" + i);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    userIds.add(keys.getLong(1));
                }
            }
        }
    }

    @AfterAll
    static void tearDown() throws Exception {
        cleanup();
        if (dataSource instanceof com.zaxxer.hikari.HikariDataSource hikari) {
            hikari.close();
        }
    }

    @org.junit.jupiter.api.AfterEach
    void cleanBetweenTests() throws Exception {
        cleanup();
    }

    @Test
    void twoHundredThreadsGrabTenSlotsWithoutOversell() throws Exception {
        List<LocalDateTime> slots = new ArrayList<>();
        int totalCapacity = 0;
        for (int s = 0; s < SLOT_COUNT; s++) {
            LocalDateTime start = testDate.atTime(9, 0).plusMinutes(30L * s);
            slots.add(start);
            touchedSlots.add(start);
            totalCapacity += slotCapacity(start);
        }
        assertEquals(SLOT_COUNT * CAPACITY_PER_SLOT, totalCapacity, "10 个时段容量应为 10×4");

        CountDownLatch ready = new CountDownLatch(CONCURRENCY);
        CountDownLatch go = new CountDownLatch(1);
        List<Outcome> outcomes = runAll(CONCURRENCY, i -> () -> {
            ready.countDown();
            go.await(30, TimeUnit.SECONDS);
            return tryCreate(userIds.get(i), slots.get(i % SLOT_COUNT), KEY_PREFIX + "grab-" + i);
        }, ready, go);

        int ok = 0;
        int conflicts = 0;
        int unexpected = 0;
        Throwable firstUnexpected = null;
        for (Outcome outcome : outcomes) {
            if (outcome.error == null && outcome.status == 200) {
                ok++;
                assertTrue(outcome.view != null, "成功请求应返回预约");
            } else if (outcome.error instanceof ApiException api && api.httpStatus() == 409) {
                conflicts++;
            } else {
                unexpected++;
                if (firstUnexpected == null) {
                    firstUnexpected = outcome.error;
                }
            }
        }

        int booked = 0;
        for (LocalDateTime start : slots) {
            int b = slotBooked(start);
            int c = slotCapacity(start);
            assertTrue(b <= c, start + " booked=" + b + " 超过 capacity=" + c);
            booked += b;
        }
        assertEquals(0, unexpected, "出现非 409 的意外错误: " + firstUnexpected
                + (firstUnexpected == null ? "" : " | " + firstUnexpected.getMessage()));
        assertEquals(totalCapacity, booked, "10 个时段 booked 总数应等于容量");
        assertEquals(totalCapacity, ok, "成功预约数应等于总容量");
        assertEquals(CONCURRENCY - totalCapacity, conflicts, "冲突失败数应等于 200 - 总容量");
        assertEquals(totalCapacity, countTempAppointments(), "临时账号产生的预约条数应等于容量");
        assertEquals(0, countDuplicateSlotRows(), "同一用户同一门店同一时段不应产生重复有效预约");

        cleanup();
    }

    @Test
    void sameIdempotencyKeyTenTimesCreatesOneAppointment() throws Exception {
        // 选一个不在抓号 09:00–13:30 内的独立时段，避免和上一个用例相互影响
        LocalDateTime start = testDate.atTime(15, 0);
        touchedSlots.add(start);
        int before = slotBooked(start);
        assertTrue(before < slotCapacity(start), "幂等测试时段应仍有容量");
        long userId = userIds.get(0);
        CurrentUser user = new CurrentUser(userId, USER_PREFIX + "0", "并发测试0", Role.CUSTOMER);
        String key = KEY_PREFIX + "idem";

        CountDownLatch ready = new CountDownLatch(10);
        CountDownLatch go = new CountDownLatch(1);
        final LocalDateTime slot = start;
        List<Outcome> outcomes = runAll(10, i -> () -> {
            ready.countDown();
            go.await(30, TimeUnit.SECONDS);
            try {
                AppointmentView view = service.create(user,
                        new AppointmentService.CreateCommand(STORE_ID, SERVICE_ID, slot.toString(), "幂等并发测试"),
                        key);
                return new Outcome(200, view, null);
            } catch (RuntimeException e) {
                return new Outcome(-1, null, e);
            }
        }, ready, go);

        Set<Long> ids = new HashSet<>();
        for (Outcome outcome : outcomes) {
            if (outcome.error != null) {
                throw new AssertionError("幂等请求不应失败: " + outcome.error, outcome.error);
            }
            assertEquals(200, outcome.status);
            ids.add(outcome.view.id());
        }
        assertEquals(1, ids.size(), "同一 Idempotency-Key 10 次应返回同一预约 id");
        assertEquals(1, countByRequestId(key), "库里该 Idempotency-Key 只能有 1 单");
        assertEquals(before + 1, slotBooked(start), "只应扣 1 个容量");

        cleanup();
    }

    // ------------------------------------------------------------------

    private record Outcome(int status, AppointmentView view, Throwable error) {
    }

    private static Outcome tryCreate(long userId, LocalDateTime start, String requestId) {
        CurrentUser user = new CurrentUser(userId, USER_PREFIX + userId, "并发测试" + userId, Role.CUSTOMER);
        try {
            AppointmentView view = service.create(user,
                    new AppointmentService.CreateCommand(STORE_ID, SERVICE_ID, start.toString(), "并发测试"),
                    requestId);
            return new Outcome(200, view, null);
        } catch (ApiException e) {
            return new Outcome(e.httpStatus(), null, e);
        } catch (RuntimeException e) {
            return new Outcome(-1, null, e);
        }
    }

    private interface TaskFactory {
        Callable<Outcome> create(int index);
    }

    private static List<Outcome> runAll(int count, TaskFactory factory, CountDownLatch ready, CountDownLatch go)
            throws InterruptedException, ExecutionException, java.util.concurrent.TimeoutException {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(factory.create(i)));
            }
            ready.await(30, TimeUnit.SECONDS);
            go.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get(120, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private static LocalDate nextOpenDate(LocalDate today) {
        LocalDate date = today.plusDays(1);
        while (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    private static void ensureSlots(LocalDate date, int count) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            for (int i = 0; i < count; i++) {
                LocalDateTime start = date.atTime(9, 0).plusMinutes(30L * i);
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT COUNT(*) FROM store_slot WHERE store_id = ? AND slot_start = ?")) {
                    ps.setLong(1, STORE_ID);
                    ps.setTimestamp(2, Timestamp.valueOf(start));
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        if (rs.getInt(1) == 0) {
                            throw new IllegalStateException("测试时段不存在：" + start + "（种子窗口未覆盖 " + date + "）");
                        }
                    }
                }
            }
        }
    }

    private static long tempUserId(int index) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT id FROM user WHERE username = ?")) {
            ps.setString(1, USER_PREFIX + index);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("临时账号不存在：" + USER_PREFIX + index);
                }
                return rs.getLong(1);
            }
        }
    }

    private static int slotCapacity(LocalDateTime start) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT capacity FROM store_slot WHERE store_id = ? AND slot_start = ?")) {
            ps.setLong(1, STORE_ID);
            ps.setTimestamp(2, Timestamp.valueOf(start));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int slotBooked(LocalDateTime start) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT booked FROM store_slot WHERE store_id = ? AND slot_start = ?")) {
            ps.setLong(1, STORE_ID);
            ps.setTimestamp(2, Timestamp.valueOf(start));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int countTempAppointments() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT COUNT(*) FROM appointment WHERE request_id LIKE ? AND status IN ('BOOKED','CHECKED_IN')")) {
            ps.setString(1, KEY_PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int countDuplicateSlotRows() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT COUNT(*) FROM (SELECT user_id, store_id, slot_start, COUNT(*) c FROM appointment "
                             + "WHERE request_id LIKE ? AND status IN ('BOOKED','CHECKED_IN') "
                             + "GROUP BY user_id, store_id, slot_start HAVING c > 1) t")) {
            ps.setString(1, KEY_PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int countByRequestId(String requestId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT COUNT(*) FROM appointment WHERE request_id = ?")) {
            ps.setString(1, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** 删除临时账号产生的预约（先回滚被占用的 store_slot.booked）、删除临时账号。 */
    private static void cleanup() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            boolean original = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                List<LocalDateTime> occupied = new ArrayList<>();
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT slot_start FROM appointment WHERE request_id LIKE ? AND status IN ('BOOKED','CHECKED_IN')")) {
                    ps.setString(1, KEY_PREFIX + "%");
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            occupied.add(rs.getTimestamp(1).toLocalDateTime());
                        }
                    }
                }
                for (LocalDateTime start : occupied) {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "UPDATE store_slot SET booked = booked - 1 WHERE store_id = ? AND slot_start = ? AND booked > 0")) {
                        ps.setLong(1, STORE_ID);
                        ps.setTimestamp(2, Timestamp.valueOf(start));
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM appointment WHERE request_id LIKE ?")) {
                    ps.setString(1, KEY_PREFIX + "%");
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "DELETE FROM user WHERE username LIKE ? AND role = 'CUSTOMER' AND password_hash = 'x'")) {
                    ps.setString(1, USER_PREFIX + "%");
                    ps.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(original);
            }
        }
    }
}
