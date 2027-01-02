package demo.order_hub_system.common.db;

import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.sql.SQLException;

/**
 * connection-leak-20261229: "테스트가 끝났는데 사용 중인 커넥션이 남아 있으면" 누수로 보고 실패시키는 검사.
 * 누수를 사람이 서버가 멈춘 뒤에 찾는 대신, 누수 코드가 들어오는 순간 CI가 잡게 한다.
 *
 * 주의: 커넥션이 풀로 돌아오는 데 아주 짧은 시간이 걸릴 수 있어(스레드 종료 직후 등) 잠깐 기다리며 확인한다.
 */
public final class ConnectionLeakGuard {

    private ConnectionLeakGuard() {
    }

    public static void assertNoActiveConnections(DataSource dataSource) {
        HikariDataSource hikari;
        try {
            hikari = dataSource.unwrap(HikariDataSource.class);
        } catch (SQLException e) {
            throw new IllegalStateException("HikariDataSource가 아니라 검사할 수 없습니다", e);
        }
        int active = 0;
        for (int i = 0; i < 20; i++) { // 최대 약 1초
            active = hikari.getHikariPoolMXBean().getActiveConnections();
            if (active == 0) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("테스트가 끝났는데 반환되지 않은 커넥션이 " + active + "개 남아 있습니다 (커넥션 누수 의심)");
    }
}
