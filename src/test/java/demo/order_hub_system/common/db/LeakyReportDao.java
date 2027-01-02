package demo.order_hub_system.common.db;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * connection-leak-20261229: 커넥션 누수를 재현하기 위한 테스트 전용 DAO. 운영 코드에는 이런 코드를 두지 않는다.
 * 옛날 JDBC/JSP 코드에서 흔한 패턴: getConnection() 후 close()를 잊거나, 예외가 나면 close()까지 도달하지 못한다.
 */
class LeakyReportDao {

    private final DataSource dataSource;
    /** 테스트가 끝나면 누수된 커넥션을 정리하기 위한 참조 (실제 누수 코드에는 당연히 없다) */
    private final List<Connection> leakedForCleanup = new ArrayList<>();

    LeakyReportDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 누수: 커넥션을 꺼내 쓰고 닫지 않는다 */
    long countUsersLeaky() throws SQLException {
        Connection con = dataSource.getConnection();
        leakedForCleanup.add(con);
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM users")) {
            rs.next();
            return rs.getLong(1);
        }
        // con.close()가 없다
    }

    /** 예외 경로에서만 새는 패턴: 정상 경로는 닫지만 쿼리가 실패하면 닫지 못한다 */
    long countBrokenTableLeakyOnError() throws SQLException {
        Connection con = dataSource.getConnection();
        leakedForCleanup.add(con);
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM no_such_table")) {
            rs.next();
            long n = rs.getLong(1);
            con.close();
            return n;
        }
        // 위 쿼리가 예외를 던지면 con.close()를 지나치고 메서드를 빠져나간다
    }

    /** 수정판: try-with-resources가 예외가 나도 반드시 닫는다 */
    long countUsersFixed() throws SQLException {
        try (Connection con = dataSource.getConnection();
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM users")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** 테스트 정리용: 누수된 커넥션을 풀에 돌려준다 */
    void closeLeaked() {
        for (Connection con : leakedForCleanup) {
            try {
                con.close();
            } catch (SQLException ignored) {
                // 정리 단계의 실패는 무시
            }
        }
        leakedForCleanup.clear();
    }
}
