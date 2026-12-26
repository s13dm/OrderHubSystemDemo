package demo.order_hub_system.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * observability-metrics-20261226: 운영 설정(application.yaml)의 지표 노출 범위를 고정한다.
 * 테스트 설정이 main 설정을 통째로 덮으므로 파일을 직접 읽어 확인한다.
 */
class ManagementConfigTest {

    @Test
    void managementPort_isSeparate_localOnly_andExposesOnlyWhatIsNeeded() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yaml"));
        Properties properties = yaml.getObject();

        assertThat(properties.get("management.server.port")).isEqualTo(9091);
        assertThat(properties.get("management.server.address")).isEqualTo("127.0.0.1");
        assertThat(properties.getProperty("management.endpoints.web.exposure.include"))
                .isEqualTo("health,info,prometheus");
    }
}
