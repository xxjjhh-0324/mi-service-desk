package com.xiaomi.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 源码一致性冒烟：防止工作区文件被回退/截断而未被发现（如 M0 的 JobScheduler 被整文件覆盖成旧版）。
 * 只读源码文本，不连库、不依赖类加载顺序；随 {@code mvn test} 一起跑。
 */
class SourceConsistencyTest {

    private static final Path MAIN = Paths.get(System.getProperty("basedir", "."), "src", "main", "java", "com", "xiaomi");

    private static String read(String rel) throws IOException {
        return Files.readString(MAIN.resolve(rel));
    }

    @Test
    void jobSchedulerKeepsM5Behavior() throws IOException {
        String src = read("job/JobScheduler.java");
        assertTrue(src.contains("slaService.scan()"), "JobScheduler 丢了 M5 的 SlaService.scan() 调用");
        assertTrue(src.contains("public JobScheduler(SlaService slaService)"), "JobScheduler 丢了带 SlaService 的构造器");
        assertTrue(src.contains("executor.scheduleAtFixedRate(this::tick, 0, 60, TimeUnit.SECONDS)"), "调度周期应为 60 秒");
    }

    @Test
    void jobSchedulerIsWiredInAppContextListener() throws IOException {
        String src = read("web/AppContextListener.java");
        assertTrue(src.contains("new JobScheduler("), "AppContextListener 应 new JobScheduler(...) 并 start");
    }

    @Test
    void appointmentServiceStillHasIdempotencyPolling() throws IOException {
        String src = read("service/AppointmentServiceImpl.java");
        assertTrue(src.contains("findByRequestIdEventually"), "AppointmentServiceImpl 丢了幂等并发轮询");
        assertTrue(src.contains("isDuplicateKey"), "AppointmentServiceImpl 丢了唯一索引重复判断");
    }

    @Test
    void simulationPackageIsComplete() throws IOException {
        List<String> expected = List.of(
                "simulation/SimulationConfig.java", "simulation/Strategy.java", "simulation/SimulationResult.java",
                "simulation/SimulationEngine.java", "simulation/BusinessClock.java",
                "simulation/SimulationService.java", "simulation/SimulationServiceImpl.java",
                "web/SimulationServlet.java");
        for (String rel : expected) {
            assertTrue(Files.isRegularFile(MAIN.resolve(rel)), "缺少 " + rel);
            assertTrue(Files.size(MAIN.resolve(rel)) > 500, rel + " 内容过短，疑似被截断");
        }
        String servlet = read("web/SimulationServlet.java");
        assertTrue(servlet.contains("@WebServlet(\"/api/v1/admin/simulation/run\")"));
        String svc = read("simulation/SimulationService.java");
        assertTrue(svc.contains("String generatedAt"), "generatedAt 必须保持 String（项目 Jackson 无 jsr310）");
    }

    @Test
    void boardHasSimulationPanelAndApiHasMethod() throws IOException {
        Path webapp = Paths.get(System.getProperty("basedir", "."), "src", "main", "webapp");
        String board = Files.readString(webapp.resolve("board.html"));
        assertEquals(1, count(board, "id=\"sim-panel\""), "board.html 应恰好有一个仿真面板");
        assertTrue(board.contains("id=\"sim-run\""));
        assertTrue(board.contains("is-yours"));
        String api = Files.readString(webapp.resolve("assets/api.js"));
        assertTrue(api.contains("'/admin/simulation/run'") || api.contains("\"/admin/simulation/run\""),
                "api.js 缺 simulation 方法");
    }

    private static int count(String s, String sub) {
        int n = 0, i = 0;
        while ((i = s.indexOf(sub, i)) >= 0) {
            n++;
            i += sub.length();
        }
        return n;
    }
}
