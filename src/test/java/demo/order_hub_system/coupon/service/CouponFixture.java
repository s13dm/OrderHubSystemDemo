package demo.order_hub_system.coupon.service;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * coupon-lock-contention-20261229: 쿠폰 테스트 공용 데이터 준비/정리.
 * 테스트가 커밋한 데이터가 같은 H2의 다른 테스트에 남지 않도록(study/study_flaky-test-shared-db-leak-and-class-order.md)
 * 만든 것에는 접두사를 붙이고, 정리 후 개수가 처음과 같은지 확인할 수 있게 한다.
 */
class CouponFixture {

    static final String PREFIX = "cpn-test-";

    private final JdbcTemplate jdbc;
    private final String tag = PREFIX + UUID.randomUUID().toString().substring(0, 8) + "-";

    CouponFixture(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    long couponCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coupons", Long.class);
    }

    long issueCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coupon_issues", Long.class);
    }

    long userCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class);
    }

    long createCoupon(String name, int total) {
        jdbc.update("INSERT INTO coupons(name, total_quantity, issued_count, created_at) VALUES (?, ?, 0, CURRENT_TIMESTAMP)",
                tag + name, total);
        return jdbc.queryForObject("SELECT id FROM coupons WHERE name = ?", Long.class, tag + name);
    }

    List<Long> createUsers(int count) {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String name = tag + "u" + i + "-" + UUID.randomUUID().toString().substring(0, 6);
            jdbc.update("INSERT INTO users(username, password, email, role, created_at) VALUES (?, 'x', ?, 'USER', CURRENT_TIMESTAMP)",
                    name, name + "@test.com");
            ids.add(jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, name));
        }
        return ids;
    }

    /**
     * 느린 중복 검사가 실제로 느려지도록 발급 기록을 대량으로 깐다 (실무의 "쌓인 이력 테이블" 역할).
     * 쿠폰 couponCount개 × 사용자 userCount명 = 행 수. 다른 쿠폰/사용자의 기록이라 테스트 결과에는 영향이 없다.
     */
    void seedHistory(int couponCount, int userCount) {
        jdbc.update("INSERT INTO coupons(name, total_quantity, issued_count, created_at) "
                + "SELECT ? || x, 1, 1, CURRENT_TIMESTAMP FROM system_range(1, ?)", tag + "seed-c", couponCount);
        jdbc.update("INSERT INTO users(username, password, email, role, created_at) "
                + "SELECT ? || x, 'x', ? || x || '@test.com', 'USER', CURRENT_TIMESTAMP FROM system_range(1, ?)",
                tag + "seed-u", tag + "seed-u", userCount);
        jdbc.update("INSERT INTO coupon_issues(coupon_id, user_id, issued_at) "
                + "SELECT c.id, u.id, CURRENT_TIMESTAMP FROM coupons c CROSS JOIN users u "
                + "WHERE c.name LIKE ? AND u.username LIKE ?", tag + "seed-c%", tag + "seed-u%");
    }

    /** 이 픽스처가 만든 모든 행을 외래키 순서대로 지운다 */
    void cleanUp() {
        jdbc.update("DELETE FROM coupon_issues WHERE coupon_id IN (SELECT id FROM coupons WHERE name LIKE ?)", tag + "%");
        jdbc.update("DELETE FROM coupon_issues WHERE user_id IN (SELECT id FROM users WHERE username LIKE ?)", tag + "%");
        jdbc.update("DELETE FROM coupons WHERE name LIKE ?", tag + "%");
        jdbc.update("DELETE FROM users WHERE username LIKE ?", tag + "%");
    }

    int issuedCountOf(long couponId) {
        return jdbc.queryForObject("SELECT issued_count FROM coupons WHERE id = ?", Integer.class, couponId);
    }

    long issueRowsOf(long couponId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coupon_issues WHERE coupon_id = ?", Long.class, couponId);
    }
}
