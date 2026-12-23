package com.xiaomi.simulation;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.Role;
import com.xiaomi.service.ApiException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 仿真服务实现：校验角色与参数 → 组装 {@link SimulationConfig} → 每个策略跑一次
 * {@link SimulationEngine#run} → 拼 CSV / Markdown 文本。
 * 不写文件、不碰 Servlet；落盘由 web 层（{@code SimulationServlet}）负责。
 */
public class SimulationServiceImpl implements SimulationService {

    @Override
    public SimulationReport run(CurrentUser user, SimulationRequest request) {
        if (user == null || user.role() != Role.ADMIN) {
            throw ApiException.forbidden("只有管理员可以运行仿真");
        }
        SimulationConfig config = configOf(request);
        List<SimulationResult> results = new ArrayList<>();
        for (Strategy strategy : config.strategies()) {
            results.add(SimulationEngine.run(config, strategy));
        }
        return SimulationReport.of(config, LocalDateTime.now(), results, null, null);
    }

    /** 把请求折成配置：未填字段用 {@link SimulationConfig#DEFAULT}，参数越界抛 400。 */
    static SimulationConfig configOf(SimulationRequest request) {
        SimulationConfig base = SimulationConfig.DEFAULT;
        if (request == null) {
            return base;
        }
        int days = request.days() == null ? base.days() : request.days();
        int appointments = request.appointments() == null ? base.appointments() : request.appointments();
        long seed = request.seed() == null ? base.seed() : request.seed();
        List<Strategy> strategies = parseStrategies(request.strategies());
        try {
            return base.with(days, appointments, seed, strategies);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    private static List<Strategy> parseStrategies(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of(Strategy.values());
        }
        List<Strategy> list = new ArrayList<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            try {
                Strategy strategy = Strategy.valueOf(name.trim().toUpperCase());
                if (!list.contains(strategy)) {
                    list.add(strategy);
                }
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("未知策略：" + name + "（可选："
                        + String.join("、", java.util.Arrays.stream(Strategy.values()).map(Enum::name).toList()) + "）");
            }
        }
        return list.isEmpty() ? List.of(Strategy.values()) : list;
    }
}
