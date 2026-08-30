package demo.order_hub_system.product.entity;

import demo.order_hub_system.product.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @Version 기반 낙관적 락(Optimistic Lock)이 실제로 동시 수정 충돌을 잡아내는지 검증하는 통합 테스트
 *
 * 왜 @DataJpaTest가 아니라 @SpringBootTest + 순수 EntityManager를 쓰는가:
 *   - 이 프로젝트가 쓰는 Spring Boot 버전에서는 spring-boot-test-autoconfigure 모듈이
 *     spring-boot-test에만 의존할 뿐, @DataJpaTest/TestEntityManager를 제공하는
 *     JPA 테스트 슬라이스가 현재 의존성 그래프 어디에도 없음(모듈 재구성으로 위치가 바뀌었거나 빠짐)
 *   - 대신 JPA 표준 API인 EntityManager(jakarta.persistence)를 직접 주입받아
 *     동일한 "동시 수정 충돌" 시나리오를 재현 - 특정 Boot 버전의 테스트 슬라이스에 의존하지 않아 더 안전함
 *
 * @SpringBootTest(webEnvironment = NONE) : 내장 톰캣을 띄우지 않고 스프링 컨텍스트만 로드
 *   - Repository 계층만 검증하면 되므로 웹 서버가 필요 없어 더 가볍고 빠름
 * @Transactional : 테스트 메서드 전체를 하나의 트랜잭션으로 묶고, 끝나면 자동 롤백 (테스트 간 격리)
 * src/test/resources/application.yaml : 테스트 시 MySQL 대신 H2 인메모리 DB를 사용하도록 오버라이드
 *
 * TDD로 작성했던 순서 (Red → Green):
 *   1. RED   : 이 테스트를 먼저 작성 → 당시 Product에 @Version 필드가 없어서
 *              두 번째 save가 그냥 이전 값을 덮어쓸 뿐 예외가 발생하지 않아 테스트 실패
 *   2. GREEN : Product에 `@Version private Long version;` 필드를 추가 → 테스트 통과
 *
 * 시나리오: "동시에 같은 상품을 조회한 두 요청 중, 나중에 저장하는 쪽이 충돌을 감지해야 한다"
 *   실제 스레드를 띄우지 않고도, 하나의 EntityManager 안에서 조회→detach를 반복해
 *   "서로 다른 시점에 읽은 두 트랜잭션"을 결정적(deterministic)으로 재현한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class ProductOptimisticLockTest {

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private ProductRepository productRepository;

    @Test
    @DisplayName("서로 다른 두 요청이 같은 상품을 동시에 읽고 수정하면, 나중에 저장하는 쪽에서 낙관적 락 예외가 발생한다")
    void concurrentUpdate_throwsOptimisticLockException() {
        // given: 재고 10개인 상품을 저장하고, 영속성 컨텍스트를 비워서 이후 조회가 DB를 다시 타게 함
        Product saved = productRepository.saveAndFlush(
                Product.builder().name("동시성 테스트 상품").price(new BigDecimal("1000")).stockQuantity(10).build());
        Long id = saved.getId();
        em.clear();

        // "서로 다른 두 요청(트랜잭션)"이 정확히 같은 시점에 이 상품을 읽었다고 가정 → 둘 다 version=0
        Product staleA = productRepository.findById(id).orElseThrow();
        Product staleB = productRepository.findById(id).orElseThrow();
        assertThat(staleA.getVersion()).isEqualTo(staleB.getVersion());

        // 둘 다 영속성 컨텍스트에서 분리(detach) → 이후 save()는 병합(merge) 방식으로 처리되어
        // "각자 들고 있던 스냅샷을 나중에 반영하려는" 상황을 재현할 수 있음
        em.clear();

        // when: A가 먼저 재고를 차감하고 저장 → DB의 version이 0 → 1로 올라감
        staleA.decreaseStock(3);
        productRepository.saveAndFlush(staleA);
        em.clear(); // A가 병합되며 영속화된 인스턴스도 컨텍스트에서 제거 (B와의 id 충돌 방지)

        // then: B는 여전히 옛 버전(version=0)을 들고 있는 채로 저장을 시도 → 충돌 감지되어 예외 발생
        staleB.decreaseStock(2);
        assertThatThrownBy(() -> productRepository.saveAndFlush(staleB))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        // 최종 재고는 먼저 커밋에 성공한 A의 차감(3개)만 반영되어야 함 (B는 실패했으므로 반영되지 않음)
        em.clear();
        Product result = productRepository.findById(id).orElseThrow();
        assertThat(result.getStockQuantity()).isEqualTo(7);
        assertThat(result.getVersion()).isEqualTo(1L);
    }
}
