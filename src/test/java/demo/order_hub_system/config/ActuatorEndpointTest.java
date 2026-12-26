package demo.order_hub_system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * observability-metrics-20261226: 지표 엔드포인트가 "관리 포트"에서만, 필요한 것만 열리는지 검증
 *   - 관리 포트: health·prometheus는 로그인 없이 읽힘(Prometheus 수집용), 그 밖의 엔드포인트는 거부
 *   - 서비스 포트: 지표가 보이지 않는다
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        // 거부 규칙을 검증하려고 env까지 일부러 노출한다
        "management.endpoints.web.exposure.include=health,prometheus,env",
        "management.prometheus.metrics.export.enabled=true"
})
class ActuatorEndpointTest {

    @LocalServerPort
    private int serverPort;
    @LocalManagementPort
    private int managementPort;

    private HttpResponse<String> get(int port, String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("관리 포트에서 health와 prometheus는 로그인 없이 읽힌다")
    void healthAndPrometheus_areReadableOnManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("hikaricp_connections", "jvm_memory_used_bytes");
    }

    @Test
    @DisplayName("다른 관리 엔드포인트는 노출 설정에 있어도 거부한다")
    void otherEndpoints_areDenied() throws Exception {
        assertThat(get(managementPort, "/actuator/env").statusCode()).isIn(401, 403);
    }

    @Test
    @DisplayName("서비스 포트에서는 지표를 읽을 수 없다")
    void servicePort_doesNotServeMetrics() throws Exception {
        HttpResponse<String> response = get(serverPort, "/actuator/prometheus");
        assertThat(response.statusCode()).isNotEqualTo(200);
        assertThat(response.body()).doesNotContain("hikaricp_connections");
    }
}
