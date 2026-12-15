package demo.order_hub_system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway 마이그레이션이 실제로 실행되고 스키마가 엔티티와 맞는지 검증 (브랜치: flyway-schema-migration-20261215)
 *
 * 이유: 예전 테스트 설정은 ddl-auto=create-drop이라 Hibernate가 스키마를 직접 만들었다.
 *   이러면 V1__*.sql이 틀리거나 빠져도 테스트가 통과해서 마이그레이션이 한 번도 검증되지 않았다.
 *   이제 테스트도 Flyway가 V1을 실행하고 Hibernate는 validate만 하므로, 스크립트와 엔티티가 어긋나면
 *   컨텍스트 자체가 못 떠서(Schema validation: missing column ...) 모든 테스트가 실패한다.
 *
 * 검증하는 것:
 *   1. flyway_schema_history에 V1이 성공(success)으로 기록되어 있다 (마이그레이션이 정말 실행됨).
 *   2. 엔티티 5개의 테이블이 모두 존재한다 (flyway_schema_history 등 다른 테이블이 있어도 무관하도록 포함 여부만 본다).
 *
 * 변이 확인: V1에서 users.locked_until 컬럼을 지우면 컨텍스트 로딩이 "missing column [locked_until]"로 실패함을 확인했다.
 *
 * 참고: study/study_flyway-schema-migration.md
 */
@SpringBootTest
class FlywayMigrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    @DisplayName("V1 마이그레이션이 성공으로 기록되어 있다")
    void v1_isAppliedSuccessfully() {
        Boolean success = jdbc.queryForObject(
                "SELECT \"success\" FROM \"flyway_schema_history\" WHERE \"version\" = '1'", Boolean.class);
        assertThat(success).isTrue();
    }

    @Test
    @DisplayName("엔티티 5개의 테이블이 마이그레이션으로 만들어졌다")
    void entityTables_exist() {
        java.util.List<String> tables = jdbc.queryForList(
                "SELECT LOWER(TABLE_NAME) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_TYPE = 'BASE TABLE' AND TABLE_SCHEMA = 'PUBLIC'", String.class);
        assertThat(tables).contains("users", "products", "orders", "order_status_history", "payments");
    }
}
