package demo.order_hub_system.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * connection-leak-20261229: 커넥션 누수를 "사람이 찾기 전에 시스템이 알리는" 설정이 운영에서 실제로 살아 있는지 지키는 테스트.
 *
 * 검증 내용:
 *   1. 운영 application.yaml에 누수 감지 임계값이 켜져 있고, 정상 처리 시간보다는 충분히 크고(오탐 방지) 너무 크지 않은 값이다
 *   2. Prometheus 알림 규칙(monitoring/alerts.yml)이 참조하는 Hikari 지표 이름이 실제 앱이 내보내는 지표와 일치한다
 *      — 이름이 틀리면 알림은 에러 없이 조용히 "절대 울리지 않는" 상태가 되기 때문에 테스트로 고정한다
 *   3. prometheus.yml이 규칙 파일을 읽고, docker-compose가 그 파일을 컨테이너에 마운트한다
 *
 * 한계: 알림 규칙의 PromQL 문법 자체와 실제 알림 발송은 검증하지 않는다(이 환경엔 Prometheus가 없다).
 *
 * 1·3은 파일을 직접 읽는다: 테스트용 application.yaml이 운영 설정을 가려서 컨텍스트로는 운영 값을 읽을 수 없다
 * (DdlAutoConfigTest와 같은 이유).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class HikariMonitoringConfigTest {

    private static final Path APPLICATION_YAML = Path.of("src/main/resources/application.yaml");
    private static final Path ALERTS_YAML = Path.of("monitoring/alerts.yml");
    private static final Path PROMETHEUS_YAML = Path.of("monitoring/prometheus.yml");
    private static final Path DOCKER_COMPOSE = Path.of("docker-compose.yml");

    @Autowired
    private MeterRegistry registry;

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadYaml(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            return new Yaml().load(reader);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object dig(Map<String, Object> root, String... keys) {
        Object cur = root;
        for (String key : keys) {
            if (!(cur instanceof Map)) return null;
            cur = ((Map<String, Object>) cur).get(key);
        }
        return cur;
    }

    @Test
    @DisplayName("운영 설정에 누수 감지 임계값이 켜져 있고 5초~60초 사이다")
    void productionYaml_enablesLeakDetection() throws IOException {
        Object value = dig(loadYaml(APPLICATION_YAML), "spring", "datasource", "hikari", "leak-detection-threshold");

        assertThat(value).as("spring.datasource.hikari.leak-detection-threshold").isNotNull();
        long millis = ((Number) value).longValue();
        // 너무 작으면 정상적인 긴 트랜잭션을 누수로 오탐, 너무 크면 징후를 늦게 알림
        assertThat(millis).isBetween(5_000L, 60_000L);
    }

    @Test
    @DisplayName("알림 규칙이 참조하는 Hikari 지표가 모두 실제 지표로 존재한다")
    @SuppressWarnings("unchecked")
    void alertRules_referenceRealMetrics() throws IOException {
        Map<String, Object> alerts = loadYaml(ALERTS_YAML);
        List<Map<String, Object>> groups = (List<Map<String, Object>>) alerts.get("groups");
        assertThat(groups).isNotEmpty();

        Set<String> referenced = new TreeSet<>();
        int ruleCount = 0;
        Pattern metric = Pattern.compile("hikaricp_[a-z_]+");
        for (Map<String, Object> group : groups) {
            for (Map<String, Object> rule : (List<Map<String, Object>>) group.get("rules")) {
                ruleCount++;
                assertThat(rule).containsKeys("alert", "expr", "for", "annotations");
                Matcher m = metric.matcher(String.valueOf(rule.get("expr")));
                while (m.find()) referenced.add(m.group());
            }
        }
        assertThat(ruleCount).as("알림 규칙 개수").isGreaterThanOrEqualTo(3);
        assertThat(referenced).as("규칙이 Hikari 지표를 하나도 참조하지 않음").isNotEmpty();

        for (String promName : referenced) {
            // Prometheus 이름 → Micrometer 이름: 카운터의 _total 접미사를 떼고 _ 를 . 으로
            String micrometerName = promName.replaceAll("_total$", "").replace('_', '.');
            assertThat(registry.find(micrometerName).meter())
                    .as("알림 규칙이 참조하는 지표 %s (Micrometer: %s)가 앱에 없음", promName, micrometerName)
                    .isNotNull();
        }
    }

    @Test
    @DisplayName("prometheus.yml이 알림 규칙 파일을 읽고 docker-compose가 그 파일을 마운트한다")
    @SuppressWarnings("unchecked")
    void prometheusAndCompose_wireTheAlertRules() throws IOException {
        Object ruleFiles = loadYaml(PROMETHEUS_YAML).get("rule_files");
        assertThat((List<String>) ruleFiles).contains("/etc/prometheus/alerts.yml");

        assertThat(Files.readString(DOCKER_COMPOSE)).contains("./monitoring/alerts.yml:/etc/prometheus/alerts.yml");
    }
}
