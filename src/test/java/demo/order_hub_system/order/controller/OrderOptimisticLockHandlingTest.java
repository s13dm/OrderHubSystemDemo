package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * 낙관적 락 충돌(ObjectOptimisticLockingFailureException) 처리에 대한 회귀 테스트
 *
 * 문제 상황(수정 전):
 *   Product는 @Version 기반 낙관적 락을 쓴다. 두 사용자가 같은 상품의 재고를 동시에 바꾸면
 *   나중에 커밋한 쪽에서 ObjectOptimisticLockingFailureException이 발생한다.
 *   OrderController는 이 예외를 catch하지 않아서, 예외가 그대로 서블릿 밖으로 전파되어
 *   사용자는 이유를 알 수 없는 500 에러 페이지를 보았다. (재고 자체는 트랜잭션 롤백으로 안전)
 *
 * 수정 내용:
 *   주문 생성/상태 변경/취소 컨트롤러에서 이 예외를 catch하고
 *   "다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요" 메시지를 화면에 보여준다.
 *   (자동 재시도는 하지 않음 - study/study_20260927.md "낙관적 락 충돌, 어떻게 처리할까" 참고)
 *
 * 이 테스트가 검증하는 것:
 *   서비스가 낙관적 락 충돌 예외를 던졌을 때, 컨트롤러가 예외를 밖으로 던지지 않고
 *   각 엔드포인트의 기존 UX(폼 재렌더링 / 리다이렉트 + Flash 메시지)로 안내 메시지를 전달한다.
 *
 * 서비스를 @MockitoBean으로 대체한 이유:
 *   진짜 동시 충돌을 MockMvc로 재현하려면 스레드/타이밍 제어가 필요해 테스트가 불안정해진다.
 *   실제 충돌 발생 자체는 ProductOptimisticLockTest가 이미 검증하므로, 여기서는
 *   "충돌 예외가 발생했을 때 컨트롤러가 어떻게 반응하는가"만 결정적으로 검증한다.
 *
 * TDD로 보면: 수정 전 컨트롤러에서는 예외가 MockMvc 밖으로 전파되어 세 테스트 모두 FAIL(Red),
 * 수정 후에는 PASS(Green)한다.
 *
 * (MockMvc 구성 방식은 OrderPriceTamperingTest의 설명 참고 - @AutoConfigureMockMvc 사용 불가)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OrderOptimisticLockHandlingTest {

    private static final String CONFLICT_MSG = "다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private OrderService orderService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private ObjectOptimisticLockingFailureException conflict() {
        return new ObjectOptimisticLockingFailureException("Product", 1L);
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("주문 생성 중 낙관적 락 충돌이 나면, 500이 아니라 주문 폼을 안내 메시지와 함께 다시 보여준다")
    void create_optimisticLockConflict_showsMessageOnForm() throws Exception {
        doThrow(conflict()).when(orderService).create(any(), eq("user1"));

        mockMvc.perform(post("/orders")
                        .with(csrf())
                        .param("productId", "1")
                        .param("quantity", "1"))
                .andExpect(status().isOk())
                .andExpect(view().name("order/create"))
                .andExpect(model().attribute("errorMsg", CONFLICT_MSG));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("상태 변경 중 낙관적 락 충돌이 나면, 상세 페이지로 리다이렉트하며 안내 메시지를 Flash로 전달한다")
    void updateStatus_optimisticLockConflict_redirectsWithMessage() throws Exception {
        doThrow(conflict()).when(orderService).updateStatus(anyLong(), any(OrderStatus.class), eq("admin"));

        mockMvc.perform(post("/orders/5/status")
                        .with(csrf())
                        .param("status", "CANCELLED"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", CONFLICT_MSG));
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("주문 취소 중 낙관적 락 충돌이 나면, 상세 페이지로 리다이렉트하며 안내 메시지를 Flash로 전달한다")
    void cancel_optimisticLockConflict_redirectsWithMessage() throws Exception {
        doThrow(conflict()).when(orderService).cancel(anyLong(), eq("user1"));

        mockMvc.perform(post("/orders/5/cancel")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", CONFLICT_MSG));
    }
}
