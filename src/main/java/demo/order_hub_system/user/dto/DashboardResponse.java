package demo.order_hub_system.user.dto;

import java.util.Map;

/**
 * API 응답용 대시보드 정보 — { "username", "role", "stats" } (명세: result/api-spec.md 5-4)
 *
 * stats를 별도 DTO로 감싸지 않고 OrderService.getStats()가 이미 반환하는 Map<String, Long>
 * (total/pending/processing/completed/cancelled)을 그대로 담는 이유:
 *   그 자체로 이미 API 응답에 필요한 모양이라, 감싸는 타입을 새로 만들면 같은 필드를 옮겨 적는
 *   불필요한 코드가 늘어난다. 계산 로직(화면·API가 공유하는 서비스)이 바뀌면 이 응답도 함께 정확히 바뀐다.
 */
public record DashboardResponse(String username, String role, Map<String, Long> stats) {
}
