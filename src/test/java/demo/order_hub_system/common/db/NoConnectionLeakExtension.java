package demo.order_hub_system.common.db;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;

/**
 * connection-leak-20261229: 각 테스트가 끝난 뒤 커넥션이 모두 반환됐는지 검사하는 JUnit 확장.
 * 사용: 테스트 클래스에 @ExtendWith(NoConnectionLeakExtension.class) (@SpringBootTest와 함께).
 *
 * 쓰면 안 되는 곳: 테스트 메서드가 @Transactional인 클래스. 이 확장이 스프링의 롤백보다 먼저 실행되어
 * 아직 열려 있는 테스트 트랜잭션의 커넥션을 누수로 오인한다. 커밋하는(비트랜잭션) 테스트에만 붙인다.
 */
public class NoConnectionLeakExtension implements AfterEachCallback {

    @Override
    public void afterEach(ExtensionContext context) {
        DataSource dataSource = SpringExtension.getApplicationContext(context).getBean(DataSource.class);
        ConnectionLeakGuard.assertNoActiveConnections(dataSource);
    }
}
