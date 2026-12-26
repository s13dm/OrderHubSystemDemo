package demo.order_hub_system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * order-expiry-20261226: 자동 취소는 데이터를 바꾸므로, 켜라고 하지 않으면 꺼져 있는지 검증
 * (기본으로 켜지면 앱을 띄우는 순간 기존 대기중 주문이 모두 취소된다)
 */
class OrderExpiryConfigTest {

    @Test
    @DisplayName("운영 설정의 만료 기능은 기본 꺼짐이다")
    void disabledByDefault() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yaml"));
        Properties properties = yaml.getObject();

        assertThat(properties.getProperty("order.expiry.enabled")).isEqualTo("${ORDER_EXPIRY_ENABLED:false}");
    }
}
