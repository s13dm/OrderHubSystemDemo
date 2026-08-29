package demo.order_hub_system.product.entity;

import demo.order_hub_system.product.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @Version 기반 낙관적 락(Optimistic Lock)이 실제로 동시 수정 충돌을 잡아내는지 검증하는 통합 테스트
 *
 * @DataJpaTest
 *   - JPA 관련 컴포넌트(Repository, EntityManager)만 로드하는 슬라이스 테스트
 *   - 클래스패스에 H2가 있으면(build.gradle의 testRuntimeOnly 'com.h2database:h2') 실제 MySQL 대신
 *     내장 인메모리 DB로 데이터소스를 자동 교체해줌 → 별도 DB 서버 없이 실행 가능
 *   - 기본적으로 테스트 메서드 전체가 하나의 트랜잭션으로 감싸지고, 끝나면 롤백되어 테스트 간 격리됨
 *
 * TDD로 작성했던 순서 (Red → Green):
 *   1. RED   : 이 테스트를 먼저 작성 → 당시 Product에 @Version 필드가 없어서
 *              두 번째 save가 그냥 이전 값을 덮어쓸 뿐 예외가 발생하지 않아 테스트 실패
 *              (stockQuantity 최종값이 기대와 달라지거나, assertThatThrownBy 자체가 실패)
 *   2. GREEN : Product에 `@Version private Long version;` 필드를 추가 → 테스트 통과
 *
 * 시나리오: "동시에 같은 상품을 조회한 두 요청 중, 나중에 저장하는 쪽이 충돌을 감지해야 한다"
 *   실제 스레드를 띄우지 않고도, 하나의 EntityManager 안에서 조회→detach를 반복해
 *   "서로 다른 시점에 읽은 두 트랜잭션"을 결정적(deterministic)으로 재현한다.
 */
@DataJpaTest
class ProductOptimisticLockTest {

    @Autowired
    private TestEntityManager em;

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
