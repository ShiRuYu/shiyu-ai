import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[3]
COMMON_FOUNDATION = ROOT / "modules" / "infrastructure" / "shiyu-common-foundation"
EVENT_MODULE = ROOT / "modules" / "infrastructure" / "shiyu-common-event"
BOOTSTRAP = ROOT / "modules" / "applications" / "shiyu-ai-bootstrap"


class CommonFoundationBoundaryTest(unittest.TestCase):
    def test_business_module_properties_binding_is_removed(self):
        properties = (
            COMMON_FOUNDATION
            / "src"
            / "main"
            / "java"
            / "com"
            / "shiyu"
            / "ai"
            / "common"
            / "core"
            / "module"
            / "BusinessModuleProperties.java"
        )
        composition = (
            ROOT
            / "modules"
            / "applications"
            / "shiyu-platform-composition"
            / "src"
            / "main"
            / "java"
            / "com"
            / "shiyu"
            / "ai"
            / "composition"
            / "config"
            / "PlatformCompositionAutoConfiguration.java"
        )

        self.assertFalse(properties.exists())
        source = composition.read_text(encoding="utf-8")
        self.assertNotIn("BusinessModuleProperties", source)
        self.assertNotIn("EnableConfigurationProperties", source)

    def test_state_properties_use_lombok_accessors(self):
        paths = [
            EVENT_MODULE
            / "src/main/java/com/shiyu/ai/common/event/config/EventInfrastructureProperties.java",
            ROOT
            / "modules/infrastructure/shiyu-common-storage/src/main/java/com/shiyu/ai/common/storage/config/StorageMigrationProperties.java",
            ROOT
            / "modules/infrastructure/shiyu-common-storage/src/main/java/com/shiyu/ai/common/storage/config/RedisInfrastructureProperties.java",
            ROOT
            / "modules/infrastructure/shiyu-common-storage/src/main/java/com/shiyu/ai/common/storage/config/FileInfrastructureProperties.java",
            ROOT
            / "modules/infrastructure/shiyu-common-vector/src/main/java/com/shiyu/ai/common/vector/config/VectorInfrastructureProperties.java",
            ROOT
            / "modules/infrastructure/shiyu-common-mybatis/src/main/java/com/shiyu/ai/common/mybatis/config/DatabaseInfrastructureProperties.java",
        ]

        for path in paths:
            source = path.read_text(encoding="utf-8")
            self.assertRegex(source, r"import lombok\.Getter;")
            self.assertRegex(source, r"import lombok\.Setter;")
            self.assertRegex(source, r"@(Getter|Setter)")

    def test_common_foundation_does_not_carry_optional_stacks(self):
        pom = (COMMON_FOUNDATION / "pom.xml").read_text(encoding="utf-8")
        for artifact in (
            "spring-boot-starter-webmvc",
            "spring-boot-starter-log4j2",
            "jsoup",
            "spring-kafka",
        ):
            self.assertNotIn(f"<artifactId>{artifact}</artifactId>", pom)

    def test_log4j2_is_owned_by_the_application_boundary(self):
        foundation_pom = (COMMON_FOUNDATION / "pom.xml").read_text(encoding="utf-8")
        bootstrap_pom = (BOOTSTRAP / "pom.xml").read_text(encoding="utf-8")

        self.assertNotIn("<artifactId>spring-boot-starter-log4j2</artifactId>", foundation_pom)
        self.assertIn("<artifactId>spring-boot-starter-log4j2</artifactId>", bootstrap_pom)
        self.assertIn("<artifactId>spring-boot-starter-logging</artifactId>", foundation_pom)

    def test_shared_kernel_remains_framework_free(self):
        kernel = ROOT / "modules/shared/shiyu-shared-kernel/src/main/java"
        forbidden = (
            "org.springframework",
            "org.mybatis",
            "com.mybatisflex",
            "jakarta.persistence",
            "javax.sql",
        )
        for path in kernel.rglob("*.java"):
            source = path.read_text(encoding="utf-8")
            for prefix in forbidden:
                self.assertNotIn(prefix, source, f"Framework dependency in {path}: {prefix}")

    def test_common_foundation_does_not_depend_on_domain_implementation(self):
        source_root = COMMON_FOUNDATION / "src/main/java"
        for path in source_root.rglob("*.java"):
            source = path.read_text(encoding="utf-8")
            self.assertNotRegex(
                source,
                r"com\.shiyu\.ai\.[a-z0-9]+\.implementation",
                f"Foundation must not depend on domain implementation: {path}",
            )

    def test_event_module_contains_event_sources_and_is_reactor_module(self):
        root_pom = (ROOT / "pom.xml").read_text(encoding="utf-8")
        event_pom = EVENT_MODULE / "pom.xml"
        event_source = EVENT_MODULE / "src/main/java/com/shiyu/ai/common/event"

        self.assertIn(
            "<module>modules/infrastructure/shiyu-common-event</module>", root_pom
        )
        self.assertTrue(event_pom.is_file())
        self.assertTrue(event_source.is_dir())
        self.assertGreaterEqual(len(list(event_source.rglob("*.java"))), 4)

        event_imports = "\n".join(
            path.read_text(encoding="utf-8")
            for path in event_source.rglob("*.java")
        )
        self.assertNotIn("BusinessModuleProperties", event_imports)

        # 契约模块无自动配置；实现模块各自登记且源文件存在。
        for impl in ("shiyu-common-event-spring", "shiyu-common-event-kafka"):
            module = ROOT / "modules" / "infrastructure" / impl
            self.assertIn(
                f"<module>modules/infrastructure/{impl}</module>", root_pom
            )
            imports = module / "src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports"
            for name in imports.read_text(encoding="utf-8").splitlines():
                if name.strip() and not name.startswith("#"):
                    source = module / "src/main/java" / (name.replace(".", "/") + ".java")
                    self.assertTrue(source.is_file(), f"Auto configuration source missing: {name}")

    def test_education_module_metadata_describes_toggle(self):
        metadata = (
            ROOT
            / "modules/business/education/shiyu-education-implementation/src/main/resources/META-INF/additional-spring-configuration-metadata.json"
        )
        document = json.loads(metadata.read_text(encoding="utf-8"))
        properties = {item["name"]: item for item in document["properties"]}
        self.assertEqual("java.lang.Boolean", properties["shiyu.modules.education.enabled"]["type"])
        self.assertTrue(properties["shiyu.modules.education.enabled"]["defaultValue"])


if __name__ == "__main__":
    unittest.main()
