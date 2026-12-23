package com.xiaomi;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 架构规则（需求规格 9.7「架构」/ 9.8 迁移 Spring Boot / G7 / M8 验收「ArchUnit 通过」）。
 *
 * <p>用 ArchUnit 从编译产物 target/classes 导入主代码字节码断言：
 * <ul>
 *   <li>service、dao、dispatch、sla、simulation 不依赖 Servlet API（G7）。</li>
 *   <li>核心包不依赖 web 接入层。</li>
 *   <li>dao 不依赖 service / web；simulation 只依赖 model、dispatch/sla 纯函数与共享的
 *       {@code service.ApiException}，不碰任何 {@code *ServiceImpl}、dao、web、infra。</li>
 *   <li>主代码业务类全部位于 com.xiaomi 包下（对照 target/classes 目录兜底）。</li>
 *   <li>web 层直接依赖 dao 的数量只做提示（迁移 Spring Boot 时可后置收拢）。</li>
 * </ul>
 */
@DisplayName("架构规则（ArchUnit）")
class ArchitectureTest {

    private static final String[] CORE_PACKAGES = {
            "com.xiaomi.service..",
            "com.xiaomi.dao..",
            "com.xiaomi.dispatch..",
            "com.xiaomi.sla..",
            "com.xiaomi.simulation..",
    };

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.xiaomi");
    }

    @Test
    @DisplayName("核心包不依赖 Servlet API（G7 / 9.8）")
    void corePackagesDoNotDependOnServletApi() {
        noClasses()
                .that().resideInAnyPackage(CORE_PACKAGES)
                .should().dependOnClassesThat().resideInAnyPackage("jakarta.servlet..", "javax.servlet..")
                .as("service/dao/dispatch/sla/simulation 不得依赖 Servlet API")
                .check(classes);
    }

    @Test
    @DisplayName("核心包不依赖 web 接入层")
    void corePackagesDoNotDependOnWebLayer() {
        noClasses()
                .that().resideInAnyPackage(CORE_PACKAGES)
                .should().dependOnClassesThat().resideInAPackage("com.xiaomi.web..")
                .as("核心包不得依赖 com.xiaomi.web")
                .check(classes);
    }

    @Test
    @DisplayName("dao 不依赖 service / dispatch / simulation")
    void daoDoesNotDependOnServices() {
        noClasses()
                .that().resideInAPackage("com.xiaomi.dao..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("com.xiaomi.service..", "com.xiaomi.dispatch..", "com.xiaomi.simulation..", "com.xiaomi.sla..")
                .as("dao 只依赖 model 与 infra，不反向依赖 service")
                .check(classes);
    }

    @Test
    @DisplayName("simulation 只依赖 model / dispatch 与 sla 的纯函数 / 共享 ApiException")
    void simulationDependenciesAreRestricted() {
        // 不允许的依赖：web、dao、infra、service（ApiException 除外）、dispatch 里非 DispatchScorer/QueueRanker 的类、
        // sla 里非 BusinessCalendar 的类。同时按 dependOn（含方法签名/继承）与 access（含嵌套类型成员访问）两种依赖检查。
        DescribedPredicate<JavaClass> forbidden = DescribedPredicate.describe(
                "位于 web/dao/infra，或 service 非 ApiException，或 dispatch 非 Scorer/Ranker，或 sla 非 BusinessCalendar",
                c -> {
                    String n = c.getName();
                    if (n.startsWith("[")) return false; // 数组类型
                    String outer = n.indexOf('$') >= 0 ? n.substring(0, n.indexOf('$')) : n;
                    int dot = outer.lastIndexOf('.');
                    if (dot < 0) return false;
                    String pkg = outer.substring(0, dot);
                    String simple = outer.substring(dot + 1);
                    if (pkg.equals("com.xiaomi.web") || pkg.startsWith("com.xiaomi.web.")) return true;
                    if (pkg.equals("com.xiaomi.dao") || pkg.startsWith("com.xiaomi.dao.")) return true;
                    if (pkg.equals("com.xiaomi.infra") || pkg.startsWith("com.xiaomi.infra.")) return true;
                    if ((pkg.equals("com.xiaomi.service") || pkg.startsWith("com.xiaomi.service.")) && !simple.equals("ApiException")) return true;
                    if ((pkg.equals("com.xiaomi.dispatch") || pkg.startsWith("com.xiaomi.dispatch."))
                            && !simple.equals("DispatchScorer") && !simple.equals("QueueRanker")) return true;
                    if ((pkg.equals("com.xiaomi.sla") || pkg.startsWith("com.xiaomi.sla.")) && !simple.equals("BusinessCalendar")) return true;
                    return false;
                });
        noClasses()
                .that().resideInAPackage("com.xiaomi.simulation..")
                .should().dependOnClassesThat(forbidden)
                .as("simulation 的外部依赖受限")
                .check(classes);
        noClasses()
                .that().resideInAPackage("com.xiaomi.simulation..")
                .should().accessClassesThat(forbidden)
                .as("simulation 的外部依赖受限（access）")
                .check(classes);
    }

    @Test
    @DisplayName("全部主代码业务类位于 com.xiaomi 包下")
    void allMainClassesAreUnderComXiaomi() throws IOException {
        for (String pkg : classes.stream().map(c -> c.getPackageName()).distinct().toList()) {
            if (!pkg.equals("com.xiaomi") && !pkg.startsWith("com.xiaomi.")) {
                throw new AssertionError("发现不属于 com.xiaomi 的业务类包：" + pkg);
            }
        }
        Path root = Paths.get(System.getProperty("basedir", "."), "target", "classes");
        if (Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                List<String> stray = walk.filter(p -> p.toString().endsWith(".class"))
                        .map(p -> root.relativize(p).toString().replace('\\', '/'))
                        .filter(rel -> !rel.startsWith("com/xiaomi/"))
                        .toList();
                if (!stray.isEmpty()) {
                    throw new AssertionError("com.xiaomi 之外出现编译类：" + stray);
                }
            }
        }
    }

    @Test
    @DisplayName("核心包源码无 servlet/spring 的 import（源码级复核）")
    void coreSourcesHaveNoServletOrSpringImports() throws IOException {
        Path src = Paths.get(System.getProperty("basedir", "."), "src", "main", "java", "com", "xiaomi");
        List<String> bad = List.of();
        try (Stream<Path> walk = Files.walk(src)) {
            bad = walk.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        String r = src.relativize(p).toString().replace('\\', '/');
                        return r.startsWith("service/") || r.startsWith("dao/") || r.startsWith("dispatch/")
                                || r.startsWith("sla/") || r.startsWith("simulation/");
                    })
                    .filter(p -> {
                        try {
                            for (String line : Files.readAllLines(p)) {
                                String t = line.strip();
                                if (t.startsWith("import ") && (t.contains("jakarta.servlet") || t.contains("javax.servlet")
                                        || t.contains("org.springframework"))) {
                                    return true;
                                }
                            }
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                        return false;
                    })
                    .map(p -> src.relativize(p).toString())
                    .toList();
        }
        if (!bad.isEmpty()) {
            throw new AssertionError("核心包源码出现 Servlet/Spring import：" + bad);
        }
    }

    @Test
    @DisplayName("web 层直接依赖 dao 的数量（仅提示，不计失败）")
    void webLayerDaoCouplingIsReported() {
        long direct = classes.stream()
                .filter(c -> c.getPackageName().startsWith("com.xiaomi.web"))
                .filter(c -> c.getDirectDependenciesFromSelf().stream()
                        .anyMatch(d -> d.getTargetClass().getPackageName().startsWith("com.xiaomi.dao")))
                .count();
        System.out.println("[ArchUnit 提示] web 层直接依赖 dao 的类数：" + direct + "（迁移 Spring Boot 时可后置收拢到 service）");
    }
}
