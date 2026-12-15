package demo.order_hub_system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 설정의 Flyway 도입 회귀 테스트 (브랜치: flyway-schema-migration-20261215)
 *
 * 이유: 스키마 관리를 Hibernate(ddl-auto)에서 Flyway로 옮기면서, 누군가 ddl-auto를 다시 update/create로
 *   돌리면 "스크립트가 만든 스키마"와 "Hibernate가 바꾼 스키마"가 섞여 이력이 무의미해진다.
 *
 * 검증하는 것:
 *   1. 운영 application.yaml의 ddl-auto는 validate다 (검사만 하고 스키마는 건드리지 않는다).
 *   2. 이미 Hibernate가 만든 기존 DB를 위해 baseline-on-migrate가 켜져 있고 baseline-version이 1이다
 *      (꺼져 있으면 기존 DB에서 V1이 "table already exists"로 실패하고, 값이 1이 아니면 V1이 다시 실행되거나 건너뛰어진다).
 *   3. docker-compose.yml의 ddl-auto도 validate이고 application.yaml과 같다.
 *
 * 왜 컨텍스트를 띄우지 않고 파일을 직접 읽는가: src/test/resources/application.yaml(H2)이 운영 설정을 가리기 때문
 *   (DdlAutoConfigTest와 같은 이유).
 *
 * 참고: study/study_flyway-schema-migration.md
 */
class FlywayConfigTest {

    private static final Path APPLICATION_YAML = Path.of("src/main/resources/application.yaml");
    private static final Path DOCKER_COMPOSE = Path.of("docker-compose.yml");

    @Test
    @DisplayName("운영 application.yaml의 ddl-auto는 validate다")
    void applicationYaml_ddlAuto_isValidate() {
        assertThat(readYaml().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    @DisplayName("기존 DB를 위해 baseline-on-migrate=true, baseline-version=1이다")
    void applicationYaml_flywayBaseline_isConfigured() {
        Properties yaml = readYaml();
        assertThat(yaml.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
        assertThat(yaml.getProperty("spring.flyway.baseline-version")).isEqualTo("1");
    }

    @Test
    @DisplayName("docker-compose.yml의 ddl-auto도 validate다")
    void dockerCompose_ddlAuto_isValidate() throws IOException {
        Pattern pattern = Pattern.compile("^\\s*SPRING_JPA_HIBERNATE_DDL_AUTO:\\s*(\\S+)\\s*$");
        String value = null;
        for (String line : Files.readAllLines(DOCKER_COMPOSE)) {
            if (line.trim().startsWith("#")) {
                continue;
            }
            Matcher matcher = pattern.matcher(line);
            if (matcher.matches()) {
                value = matcher.group(1);
            }
        }
        assertThat(value).isEqualTo("validate");
    }

    private Properties readYaml() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource(APPLICATION_YAML));
        Properties properties = yaml.getObject();
        assertThat(properties).as("application.yaml을 읽을 수 있어야 한다").isNotNull();
        return properties;
    }
}
