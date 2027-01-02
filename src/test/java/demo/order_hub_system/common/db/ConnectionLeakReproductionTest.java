package demo.order_hub_system.common.db;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.read.ListAppender;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * connection-leak-20261229: "커넥션을 반환하지 않는 코드가 풀을 비우면, 무관한 기능까지 멈춘다"는 장애를 재현하고
 * 수정·누수 감지가 동작하는지 검증한다 (process/process_connection-leak-pool-exhaustion.md 가설 H1~H4).
 *
 * 검증 내용:
 *   1. (H1, H2) 풀 크기(3)만큼 누수 호출이 쌓이면 지표에 사용 중 3 / 유휴 0이 보이고, 누수와 무관한 조회(UserRepository)도
 *      커넥션 대기 타임아웃으로 실패한다
 *   2. 예외가 나는 요청에서만 새는 패턴도 같은 결과를 낸다
 *   3. (H3) try-with-resources 수정판은 풀 크기의 수십 배를 호출해도 풀이 유지된다
 *   4. (H4) leak-detection-threshold가 켜져 있으면 누수를 낸 메서드 이름이 스택 트레이스와 함께 WARN 로그로 남는다
 *   5. (H6) 테스트 감시자(ConnectionLeakGuard)가 누수를 잡아내고, 반환하면 통과시킨다
 *
 * 설정 메모: Hikari는 누수 감지 임계값을 2초 미만으로 받지 않는다(2초 미만이면 꺼짐). 그래서 2000ms로 두고 3초쯤 기다린다.
 * Flyway는 기동 시 커넥션을 여러 개 쓰므로 앱 풀과 분리한다 (PaymentConnectionPoolTest와 같은 방식).
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=3",
        "spring.datasource.hikari.minimum-idle=3",
        "spring.datasource.hikari.connection-timeout=500",
        "spring.datasource.hikari.leak-detection-threshold=2000",
        "spring.flyway.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.flyway.user=sa"
})
class ConnectionLeakReproductionTest {

    private static final int POOL_SIZE = 3;

    @Autowired
    private DataSource dataSource;
    @Autowired
    private UserRepository userRepository;

    private LeakyReportDao dao;
    private ListAppender<ILoggingEvent> leakLog;
    private Logger leakLogger;

    @BeforeEach
    void setUp() {
        dao = new LeakyReportDao(dataSource);
        leakLogger = (Logger) LoggerFactory.getLogger("com.zaxxer.hikari.pool.ProxyLeakTask");
        leakLog = new ListAppender<>();
        leakLog.start();
        leakLogger.addAppender(leakLog);
    }

    @AfterEach
    void tearDown() {
        leakLogger.detachAppender(leakLog);
        dao.closeLeaked();
    }

    private HikariPoolMXBean pool() {
        return ((HikariDataSource) dataSource).getHikariPoolMXBean();
    }

    @Test
    @DisplayName("누수 호출이 풀 크기만큼 쌓이면 지표에 징후가 보이고, 무관한 조회도 커넥션 대기 타임아웃으로 실패한다")
    void leakedConnections_exhaustPool_andBreakUnrelatedFeatures() throws SQLException {
        assertThat(userRepository.count()).isGreaterThanOrEqualTo(0); // 누수 전에는 정상

        for (int i = 0; i < POOL_SIZE; i++) {
            dao.countUsersLeaky(); // 각 호출이 정상 결과를 돌려주므로 호출하는 쪽에서는 이상을 알 수 없다
        }

        // H2: 고갈 징후 — 사용 중 = 풀 크기, 유휴 = 0
        assertThat(pool().getActiveConnections()).isEqualTo(POOL_SIZE);
        assertThat(pool().getIdleConnections()).isZero();

        // H1: 누수와 전혀 무관한 기능이 실패한다
        assertThatThrownBy(() -> userRepository.count())
                .hasRootCauseInstanceOf(SQLException.class)
                .hasStackTraceContaining("Connection is not available");
    }

    @Test
    @DisplayName("예외가 나는 요청에서만 새는 코드도 반복되면 풀을 비운다")
    void leakOnlyOnErrorPath_alsyExhaustsPool() {
        for (int i = 0; i < POOL_SIZE; i++) {
            assertThatThrownBy(dao::countBrokenTableLeakyOnError).isInstanceOf(SQLException.class);
        }

        assertThat(pool().getActiveConnections()).isEqualTo(POOL_SIZE);
        assertThatThrownBy(() -> userRepository.count()).hasStackTraceContaining("Connection is not available");
    }

    @Test
    @DisplayName("try-with-resources로 고친 코드는 풀 크기의 수십 배를 호출해도 풀이 유지된다")
    void fixedCode_neverExhaustsPool() throws SQLException {
        for (int i = 0; i < POOL_SIZE * 30; i++) {
            dao.countUsersFixed();
        }

        assertThat(pool().getActiveConnections()).isZero();
        assertThat(userRepository.count()).isGreaterThanOrEqualTo(0);
    }

    @Test
    @DisplayName("누수 감지를 켜 두면 누수를 낸 메서드 이름이 스택 트레이스와 함께 WARN 로그로 남는다")
    void leakDetection_logsWhereTheConnectionWasTaken() throws Exception {
        dao.countUsersLeaky();

        Thread.sleep(3000); // 임계값(2초)이 지나 감지 작업이 실행되기를 기다림

        assertThat(leakLog.list)
                .as("누수 감지 로그가 있어야 한다")
                .anySatisfy(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.WARN);
                    assertThat(stackOf(event)).contains("LeakyReportDao.countUsersLeaky");
                });
    }

    @Test
    @DisplayName("테스트 감시자(ConnectionLeakGuard)는 반환되지 않은 커넥션이 있으면 실패하고, 반환하면 통과한다")
    void guard_detectsLeakedConnection() throws SQLException {
        dao.countUsersLeaky();

        assertThatThrownBy(() -> ConnectionLeakGuard.assertNoActiveConnections(dataSource))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("커넥션 누수");

        dao.closeLeaked();
        ConnectionLeakGuard.assertNoActiveConnections(dataSource); // 예외 없이 통과
    }

    private static String stackOf(ILoggingEvent event) {
        IThrowableProxy proxy = event.getThrowableProxy();
        StringBuilder sb = new StringBuilder();
        if (proxy != null) {
            for (StackTraceElementProxy e : proxy.getStackTraceElementProxyArray()) {
                sb.append(e.getStackTraceElement()).append('\n');
            }
        }
        return sb.toString();
    }
}
