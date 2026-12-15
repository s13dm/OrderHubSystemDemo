package demo.order_hub_system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 설정(application.yaml, docker-compose.yml)의 ddl-auto 회귀 테스트
 *
 * 문제 상황(수정 전):
 *   두 설정 모두 ddl-auto가 create였다. create는 앱이 시작될 때마다 기존 테이블을 DROP하고
 *   새로 만들기 때문에, 재기동 한 번에 회원/상품/주문/이력이 전부 사라졌다.
 *   application.yaml 주석에는 "update로 변경"이라 적혀 있었지만 값은 create 그대로였고,
 *   docker-compose.yml은 환경변수로 application.yaml 값을 덮어쓰므로 두 곳을 함께 고쳐야 했다.
 *
 * 검증하는 것:
 *   1. application.yaml의 ddl-auto가 데이터를 지우는 값(create, create-drop)이 아니다.
 *   2. docker-compose.yml의 SPRING_JPA_HIBERNATE_DDL_AUTO도 마찬가지다.
 *   3. 두 값이 서로 같다 (한쪽만 고쳐서 도커 환경에서만 초기화되는 일을 막는다).
 *
 * 왜 이 테스트는 Spring 컨텍스트를 띄우지 않고 파일을 직접 읽는가:
 *   src/test/resources/application.yaml이 클래스패스에서 main의 application.yaml을 가려서(테스트용 H2 설정,
 *   ddl-auto: create-drop), 컨텍스트를 띄워 값을 읽으면 운영 설정이 아니라 테스트 설정이 읽힌다.
 *   그래서 src/main/resources/application.yaml 파일 자체를 경로로 읽는다.
 *   (Gradle 테스트의 작업 디렉터리는 프로젝트 루트이므로 상대 경로로 접근 가능)
 *
 * 한계: 이 테스트는 "설정 값"만 지킨다. 실제로 재기동해도 데이터가 남는지는 별도로
 *   MySQL 검증용 스키마에서 표식 행으로 확인했다 (process/process_ddl-auto-verify-with-separate-schema.md).
 *
 * (참고: study/study_ddl-auto-schema-management.md)
 */
class DdlAutoConfigTest {

    private static final Path APPLICATION_YAML = Path.of("src/main/resources/application.yaml");
    private static final Path DOCKER_COMPOSE = Path.of("docker-compose.yml");

    /** 시작할 때 기존 데이터를 지우는 값들 */
    private static final List<String> DATA_DESTROYING_VALUES = List.of("create", "create-drop");

    @Test
    @DisplayName("application.yaml의 ddl-auto는 데이터를 지우는 값(create, create-drop)이 아니어야 한다")
    void applicationYaml_ddlAuto_doesNotDestroyData() {
        assertThat(readApplicationYamlDdlAuto()).isNotIn(DATA_DESTROYING_VALUES);
    }

    @Test
    @DisplayName("docker-compose.yml의 SPRING_JPA_HIBERNATE_DDL_AUTO도 데이터를 지우는 값이 아니어야 한다")
    void dockerCompose_ddlAuto_doesNotDestroyData() throws IOException {
        assertThat(readDockerComposeDdlAuto()).isNotIn(DATA_DESTROYING_VALUES);
    }

    @Test
    @DisplayName("application.yaml과 docker-compose.yml의 ddl-auto 값은 서로 같아야 한다")
    void ddlAuto_isConsistentBetweenLocalAndDocker() throws IOException {
        assertThat(readDockerComposeDdlAuto()).isEqualTo(readApplicationYamlDdlAuto());
    }

    /** application.yaml에서 spring.jpa.hibernate.ddl-auto 값을 읽는다 (YAML 파서가 주석은 알아서 무시한다) */
    private String readApplicationYamlDdlAuto() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource(APPLICATION_YAML));
        Properties properties = yaml.getObject();

        assertThat(properties).as("application.yaml을 읽을 수 있어야 한다").isNotNull();
        String value = properties.getProperty("spring.jpa.hibernate.ddl-auto");
        assertThat(value).as("application.yaml에 spring.jpa.hibernate.ddl-auto가 있어야 한다").isNotNull();
        return value.trim();
    }

    /** docker-compose.yml에서 SPRING_JPA_HIBERNATE_DDL_AUTO 값을 읽는다 (주석 줄은 건너뛴다) */
    private String readDockerComposeDdlAuto() throws IOException {
        Pattern pattern = Pattern.compile("^\\s*SPRING_JPA_HIBERNATE_DDL_AUTO:\\s*(\\S+)\\s*$");
        for (String line : Files.readAllLines(DOCKER_COMPOSE)) {
            if (line.trim().startsWith("#")) {
                continue;
            }
            Matcher matcher = pattern.matcher(line);
            if (matcher.matches()) {
                return matcher.group(1);
            }
        }
        throw new AssertionError("docker-compose.yml에 SPRING_JPA_HIBERNATE_DDL_AUTO가 있어야 한다");
    }
}
