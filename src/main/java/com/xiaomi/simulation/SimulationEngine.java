package com.xiaomi.simulation;

import com.xiaomi.dispatch.DispatchScorer;
import com.xiaomi.dispatch.QueueRanker;
import com.xiaomi.model.DispatchWeights;
import com.xiaomi.model.QueueOrder;
import com.xiaomi.model.TechnicianCandidate;
import com.xiaomi.sla.BusinessCalendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 仿真引擎（规格 §11）：纯计算、不碰数据库、不依赖 Servlet，复用 {@link DispatchScorer}、
 * {@link QueueRanker}、{@link BusinessCalendar} 三个既有纯函数，保证「仿真里的派单 / SLA 口径」与线上一致。
 *
 * <h3>时间推进</h3>
 * 按营业分钟步进（1 分钟一步，周一至周六 09:00–18:00 周日跳过）。每分钟顺序：
 * ① 到点事件（诊断结束 / 维修结束 / 阻塞结束 / 补货到点）② 每日打烊补货 ③ 新到达进店队列
 * ④ 各店：排队超时流失（等超过 {@link #ABANDON_MINUTES} 营业分钟仍未开始诊断）→ 派一单（串行）。
 *
 * <h3>工单生命周期</h3>
 * 建单（进店队列）→ 派单（技师 busyCount +1）→ 诊断（diagnosisMinutes）→ 维修（服务时长 − 诊断，
 * 按技能等级折减）→ 完工。每名技师同时最多挂 {@link Strategy#maxConcurrentPerTech()} 张工单；
 * 每店每分钟最多派出一张单（补满并发位为止）。需要备件（partNeedRate）时：
 * <ul>
 *   <li>诊断时店里有库存 → 消耗 1 件，继续维修；库存降到 0 触发补货。</li>
 *   <li>库存为 0 → 记为缺件（shortage）。有备件预检（Your 系）：派单前就跳过缺件单
 *       （不占技师，留队列等补货，SLA 照常计时）；万一诊断时才发现缺件，转 WAITING_PARTS——释放技师、
 *       暂停 SLA、回队列。无预检（Baseline A/B、YOURS_NO_PARTS）：诊断后才发现缺件，工单占着技师
 *       阻塞到补货到（额外采购时间 {@link #BASELINE_BLOCK_EXTRA_MINUTES} 分钟），SLA 照常计时。</li>
 * </ul>
 * 补货：某备件库存为 0 时排一次补货，到点补回 stockPerPart；每店每日 17:59 把库存回补到 3×stockPerPart。
 * 爽约：预约当天到店未出现（noShow，外生常量）。
 */
public final class SimulationEngine {

    static final String[] SERVICE_NAMES = {"屏幕更换", "电池更换", "系统与软件", "主板维修", "进水处理"};
    /** 单量服务耗时（营业分钟，含诊断）。 */
    static final int[] SERVICE_MINUTES = {60, 45, 30, 180, 120};
    /** SLA 小时数（屏/电池/软件/主板/进水 = 2/2/1/24/48）。 */
    static final int[] SERVICE_HOURS = {2, 2, 1, 24, 48};
    /** 每店技师数（默认 3 / 3 / 2 = 8 名，与 seed.sql 对齐；非默认门店配置用 techniciansPerStore）。 */
    private static final int[] STORE_TECHS = {3, 3, 2};
    /** 顾客等超过该营业分钟（4 小时）仍未开始诊断则流失（放弃排队）。 */
    static final int ABANDON_MINUTES = 240;
    /** 长周期备件（主板 / 进水）额外补货周期：1 个营业日。 */
    private static final int LONG_PART_LEAD_MINUTES = 540;
    private static final int[] PART_LEAD_MINUTES = {0, 0, 0, LONG_PART_LEAD_MINUTES, LONG_PART_LEAD_MINUTES};
    /** 单店单种备件货架上限 = 3 × stockPerPart（每日到货只补到上限，不无限累积）。 */
    private static final int SHELF_MULTIPLIER = 3;
    /** 无预检时缺件阻塞到补货的额外营业分钟：征得上后现采购、等配件到货才开工。 */
    private static final int BASELINE_BLOCK_EXTRA_MINUTES = 60;

    private SimulationEngine() {
    }

    /** 跑一个策略。同一 config + 同一 strategy 永远得到完全相同的结果。 */
    public static SimulationResult run(SimulationConfig config, Strategy strategy) {
        Random random = new Random(config.seed());
        LocalDate startDate = LocalDate.of(2026, 1, 5).plusDays(random.nextInt(21));
        LocalDateTime windowStart = BusinessClock.nextOpen(startDate);
        long totalBusinessMinutes = (long) config.days() * BusinessClock.MINUTES_PER_DAY - 1;
        LocalDateTime windowEnd = BusinessCalendar.addBusinessMinutes(windowStart, totalBusinessMinutes);

        List<Tech> techs = generateTechnicians(config);
        List<StoreState> stores = generateStores(config, techs);
        List<Order> orders = generateOrders(config, random, windowStart, windowEnd);
        for (Order order : orders) {
            order.store = stores.get(order.storeId);
        }

        LocalDateTime cursor = windowStart;
        int nextArrival = 0;
        long techBusy = 0;
        Map<Integer, Long> assignedCount = new HashMap<>();
        while (!cursor.isAfter(windowEnd)) {
            LocalDateTime now = cursor;
            techBusy += processCompletions(orders, config, strategy, now);
            for (StoreState store : stores) {
                store.restock(now, config);
                store.topUpAtClose(now, config);
            }
            while (nextArrival < orders.size() && !orders.get(nextArrival).createdAt.isAfter(now)) {
                Order arriving = orders.get(nextArrival++);
                if (arriving.noShow) {
                    continue;
                }
                arriving.phase = Phase.PENDING;
                arriving.waitingSince = now;
                arriving.store.pending.add(arriving);
            }
            for (StoreState store : stores) {
                store.abandonOverdue(now);
                dispatchStore(store, strategy, config, now, assignedCount);
            }
            cursor = nextWorkingMinute(cursor);
        }
        return aggregate(strategy, orders, techs, windowStart, windowEnd, techBusy);
    }

    /** 当前时刻 +1 营业分钟；18:00 后跳到下一个营业日 09:00（跳过周日）。 */
    private static LocalDateTime nextWorkingMinute(LocalDateTime now) {
        LocalDateTime next = now.plusMinutes(1);
        LocalDateTime close = now.toLocalDate().atTime(BusinessClock.CLOSE_HOUR, 0);
        if (!next.isBefore(close)) {
            return BusinessClock.nextOpen(now.toLocalDate().plusDays(1));
        }
        return next;
    }

    /** 处理到点事件；返回本分钟新增的技师占用营业分钟（每名技师每挂一张单每分钟记 1 分钟）。 */
    private static long processCompletions(List<Order> orders, SimulationConfig config, Strategy strategy,
                                           LocalDateTime now) {
        long busy = 0;
        for (Order order : orders) {
            if (order.phase == Phase.WAITING_PARTS) {
                if (order.store.restockAt == null || !order.store.restockAt.isAfter(now)) {
                    resumeAfterParts(order, now);
                }
                continue;
            }
            if (order.phase != Phase.WORKING || order.assignedTech == null) {
                continue;
            }
            busy += 1;
            if (order.blockedUntil != null) {
                if (!order.blockedUntil.isAfter(now)) {
                    // 补货到：结束占位阻塞，继续维修（维修剩余分钟此前在 onDiagnosisDone 里算好）
                    order.blockedUntil = null;
                    order.repairStage = true;
                    startRepairOrFinish(order, now);
                }
                continue;
            }
            if (order.repairStage) {
                if (order.repairEndsAt != null && !order.repairEndsAt.isAfter(now)) {
                    finish(order, now);
                }
                continue;
            }
            if (order.diagnosisEndsAt != null && !order.diagnosisEndsAt.isAfter(now)) {
                onDiagnosisDone(order, config, strategy, now);
            }
        }
        return busy;
    }

    /** 等待备件恢复：SLA 顺延暂停的营业分钟、释放技师、回队列重派。 */
    private static void resumeAfterParts(Order order, LocalDateTime now) {
        if (order.pausedAt != null) {
            long paused = BusinessCalendar.businessMinutesBetween(order.pausedAt, now);
            order.effectiveDueAt = BusinessCalendar.addBusinessMinutes(order.effectiveDueAt, paused);
            order.pausedAt = null;
        }
        order.phase = Phase.PENDING;
        order.waitingSince = now;
        order.assignedOnce = true;
        order.repairStage = false;
        order.repairEndsAt = null;
        order.diagnosisEndsAt = null;
        order.assignedTech = null;
        order.store.pending.add(order);
    }

    /** 诊断结束：领件；缺件按策略走预检（WAITING_PARTS）或无预检（占位阻塞到补货到）。 */
    private static void onDiagnosisDone(Order order, SimulationConfig config, Strategy strategy, LocalDateTime now) {
        StoreState store = order.store;
        order.diagnosisEndsAt = null;
        int remainingRepair = Math.max(0, order.totalRepairMinutes - config.diagnosisMinutes());
        if (order.assignedTech != null) {
            int lvl = order.assignedTech.skill[order.serviceIndex];
            double factor = lvl <= 1 ? 1.0 : (lvl == 2 ? 0.92 : 0.85);
            remainingRepair = (int) Math.max(0, Math.round(remainingRepair * factor));
        }
        boolean need = order.needPart;
        if (need) {
            int part = order.serviceIndex % SERVICE_NAMES.length;
            int stock = store.stock.getOrDefault(part, 0);
            if (stock > 0) {
                store.stock.put(part, stock - 1);
                order.partConsumed = true;
                if (stock - 1 == 0 && store.restockAt == null) {
                    store.triggerRestock(now, config, part);
                }
            } else {
                order.shortage = true;
                if (store.restockAt == null) {
                    store.triggerRestock(now, config, part);
                }
                if (strategy.checksPartsOnDiagnosis()) {
                    // 有预检（理论上不会走到：有预检在派单前已拦截缺件单）——兜底转等件，释放技师
                    order.phase = Phase.WAITING_PARTS;
                    order.pausedAt = now;
                    releaseTech(order);
                    return;
                }
                // 无预检：诊断后才发现缺件，技师被占位到补货到（SLA 照常计时）
                order.blockedUntil = BusinessCalendar.addBusinessMinutes(now,
                        (long) config.restockLeadMinutes() + PART_LEAD_MINUTES[part]
                                + BASELINE_BLOCK_EXTRA_MINUTES);
                order.repairRemaining = remainingRepair;
                order.repairStage = false;
                return;
            }
        }
        order.repairRemaining = remainingRepair;
        order.repairStage = true;
        startRepairOrFinish(order, now);
    }

    private static void startRepairOrFinish(Order order, LocalDateTime now) {
        int minutes = order.repairRemaining;
        order.repairRemaining = 0;
        if (minutes <= 0) {
            finish(order, now);
        } else {
            order.repairEndsAt = BusinessCalendar.addBusinessMinutes(now, minutes);
        }
    }

    private static void finish(Order order, LocalDateTime now) {
        order.phase = Phase.DONE;
        order.finishedAt = now;
        order.waitMinutes = order.waitingSince == null || order.diagnosisStartAt == null ? 0
                : (int) BusinessCalendar.businessMinutesBetween(order.waitingSince, order.diagnosisStartAt);
        order.slaMet = !now.isAfter(order.effectiveDueAt);
        if (!order.slaMet) {
            order.overtimeMinutes = BusinessCalendar.businessMinutesBetween(order.effectiveDueAt, now);
        }
        double reworkChance = 0.05 + (order.slaMet ? 0.0 : 0.15) + (order.shortage ? 0.10 : 0.0);
        order.reworked = order.reworkRoll < reworkChance;
        releaseTech(order);
    }

    private static void releaseTech(Order order) {
        Tech tech = order.assignedTech;
        if (tech != null) {
            tech.busyCount = Math.max(0, tech.busyCount - 1);
            order.assignedTech = null;
        }
    }

    // ---------------------------------------------------------------------
    // 派单
    // ---------------------------------------------------------------------

    /**
     * 店内派单：**每店每分钟最多派一单**（规格 §15 营业时段 30 分钟颗粒、容量 4，前台同一时刻
     * 只在处理一张到店单 → 派单是串行动作）。下一分钟若还有空闲技师会继续派队列里的下一张，
     * 所以忙时会自动补满并发位；同时保证同店技师的「上次派单时间」彼此错开，公平因子才有意义。
     * 有备件预检的策略（Your 系）：跳过「需要备件、该店库存为 0、且尚无在途补货」的单（它们派了也缺件），
     * 直接派队里下一张可派的单——预检的价值就在这：不让技师被缺件单占住。
     */
    private static void dispatchStore(StoreState store, Strategy strategy, SimulationConfig config,
                                      LocalDateTime now, Map<Integer, Long> assignedCount) {
        if (store.pending.isEmpty()) {
            return;
        }
        Order head = pickOrder(store, strategy, config, now);
        if (head == null) {
            return;
        }
        Tech tech = pickTechnician(store, head, strategy, config, now, assignedCount);
        if (tech == null) {
            return;
        }
        if (!store.pending.remove(head)) {
            return;
        }
        assign(head, tech, config, now);
        assignedCount.merge(tech.id, 1L, Long::sum);
    }

    private static void assign(Order order, Tech tech, SimulationConfig config, LocalDateTime now) {
        order.phase = Phase.WORKING;
        order.assignedTech = tech;
        order.technicianId = tech.id;
        order.assignedOnce = true;
        order.repairStage = false;
        order.startAt = now;
        order.diagnosisStartAt = now;
        order.diagnosisEndsAt = BusinessCalendar.addBusinessMinutes(now, config.diagnosisMinutes());
        order.repairEndsAt = null;
        order.blockedUntil = null;
        order.repairRemaining = 0;
        tech.busyCount++;
        tech.lastAssignedAt = now;
        tech.assignedTotal++;
        tech.completed[order.serviceIndex]++;
    }

    /**
     * 队头：Your 系与 Baseline B 用 QueueRanker（优先级 REWORK > URGENT > NORMAL + aging + EDD）；
     * Baseline A（先到先得）与 YOURS_NO_SLA（去掉 SLA 项 → 不看优先级/紧急度）按创建时间。
     * 有备件预检的策略（Your 系）会跳过「需要备件、库存为 0」的缺件单（不派给技师），继续往后取可派的。
     */
    private static Order pickOrder(StoreState store, Strategy strategy, SimulationConfig config, LocalDateTime now) {
        if (store.pending.isEmpty()) {
            return null;
        }
        boolean preCheck = strategy.checksPartsOnDiagnosis();
        if (strategy.usesQueueRanker()) {
            List<QueueOrder> inputs = new ArrayList<>();
            for (Order o : store.pending) {
                if (preCheck && isBlockedByParts(o, config, now)) {
                    continue;
                }
                inputs.add(new QueueOrder(o.id, o.orderNo, o.priority, o.promisedAt, o.createdAt));
            }
            if (inputs.isEmpty()) {
                return null;
            }
            List<QueueRanker.Entry> ranked = QueueRanker.rank(inputs, now, strategy.agingCap());
            long headId = ranked.get(0).order().id();
            for (Order o : store.pending) {
                if (o.id == headId) {
                    return o;
                }
            }
        }
        for (Order o : store.pending) {
            if (preCheck && isBlockedByParts(o, config, now)) {
                continue;
            }
            return o; // pending 按 createdAt 入队顺序插入时不是有序的，下面兜底按 (createdAt,id) 取最小
        }
        return store.pending.stream()
                .filter(o -> !(preCheck && isBlockedByParts(o, config, now)))
                .min(Comparator.comparing((Order o) -> o.createdAt).thenComparingInt(o -> o.id))
                .orElse(null);
    }

    /** 有预检时：需要备件、该店这种备件库存为 0 且补货未到 → 该单暂不可派给技师。 */
    private static boolean isBlockedByParts(Order o, SimulationConfig config, LocalDateTime now) {
        if (!o.needPart) {
            return false;
        }
        int part = o.serviceIndex % SERVICE_NAMES.length;
        int stock = o.store.stock.getOrDefault(part, 0);
        return stock <= 0 && (o.store.restockAt == null || o.store.restockAt.isAfter(now));
    }

    /**
     * 选技师：只考虑未满并发位的技师。Baseline A（人工/先到先得）按工号轮转（不看技能/负载），
     * 其余走 {@link DispatchScorer}。
     */
    private static Tech pickTechnician(StoreState store, Order head, Strategy strategy, SimulationConfig config,
                                       LocalDateTime now, Map<Integer, Long> assignedCount) {
        int cap = strategy.maxConcurrentPerTech();
        List<Tech> idle = new ArrayList<>();
        for (Tech tech : store.techs) {
            if (tech.busyCount < tech.maxLoad && tech.busyCount < cap) {
                idle.add(tech);
            }
        }
        if (idle.isEmpty()) {
            return null;
        }
        DispatchWeights weights = strategy.weights();
        if (weights == null) {
            idle.sort(Comparator.comparingLong((Tech t) -> assignedCount.getOrDefault(t.id, 0L))
                    .thenComparingInt(t -> t.id));
            return idle.get(0);
        }
        List<TechnicianCandidate> candidates = new ArrayList<>();
        for (Tech tech : idle) {
            // 公平性因子（DispatchScorer 口径）：距上次派单越久越高，满分 = 1440 分钟（24 小时），
            // 从未派过单记 1.0。因为每店每分钟只派一单，同店技师的 lastAssignedAt 天然不同 →
            // 公平项在「同样空闲」的候选之间就是决定票；去掉它（YOURS_NO_FAIRNESS）后高技能技师
            // 会被反复压单，Gini 上升。
            // 负载因子：用当前并发占用（busyCount 按 cap 归一）——同店 3 名技师同时空着时它都打平，
            // 只在「有人还挂着一单诊断」时才有区别，这是它该有的口径。
            int normalizedLoad = cap <= 0 ? tech.busyCount
                    : (int) Math.min(tech.maxLoad, Math.round(tech.busyCount * (double) tech.maxLoad / cap));
            candidates.add(new TechnicianCandidate(tech.id, "技师" + tech.id, tech.maxLoad,
                    normalizedLoad, tech.skill[head.serviceIndex],
                    tech.completed[head.serviceIndex], tech.lastAssignedAt));
        }
        DispatchScorer.Context context = new DispatchScorer.Context(now, head.priority, head.effectiveDueAt,
                head.slaHours, SERVICE_NAMES[head.serviceIndex]);
        List<DispatchScorer.Scored> ranked = DispatchScorer.rank(candidates, context, weights);
        long bestId = ranked.get(0).candidate().technicianId();
        for (Tech tech : idle) {
            if (tech.id == bestId) {
                return tech;
            }
        }
        return idle.get(0);
    }

    // ---------------------------------------------------------------------
    // 生成工单 / 技师 / 门店
    // ---------------------------------------------------------------------

    /** 到达：均匀分布在营业窗口内（规格 §11.1 到达分布可配，这里取均匀 + 固定种子）。 */
    private static List<Order> generateOrders(SimulationConfig config, Random random,
                                              LocalDateTime windowStart, LocalDateTime windowEnd) {
        List<Order> list = new ArrayList<>(config.appointments());
        long spanBusinessMinutes = BusinessCalendar.businessMinutesBetween(windowStart, windowEnd) + 1;
        for (int i = 0; i < config.appointments(); i++) {
            Order order = new Order();
            order.id = i + 1;
            order.orderNo = "SIM-" + String.format("%05d", i + 1);
            order.createdAt = BusinessCalendar.addBusinessMinutes(windowStart, random.nextInt((int) spanBusinessMinutes));
            order.storeId = random.nextInt(config.stores());
            order.serviceIndex = random.nextInt(SERVICE_NAMES.length);
            order.totalRepairMinutes = SERVICE_MINUTES[order.serviceIndex];
            order.slaHours = SERVICE_HOURS[order.serviceIndex];
            double r = random.nextDouble();
            if (r < config.urgentRate()) {
                order.priority = "URGENT";
            } else if (r < config.urgentRate() + config.reworkRate()) {
                order.priority = "REWORK";
            } else {
                order.priority = "NORMAL";
            }
            order.noShow = random.nextDouble() < config.noShowRate();
            order.needPart = random.nextDouble() < config.partNeedRate();
            order.reworkRoll = random.nextDouble();
            order.promisedAt = BusinessCalendar.addBusinessMinutes(order.createdAt, 480);
            order.dueAt = BusinessCalendar.slaDueAt(order.createdAt, order.slaHours);
            order.effectiveDueAt = order.dueAt;
            list.add(order);
        }
        list.sort(Comparator.comparing((Order o) -> o.createdAt).thenComparingInt(o -> o.id));
        return list;
    }

    private static List<Tech> generateTechnicians(SimulationConfig config) {
        List<Tech> techs = new ArrayList<>();
        int id = 1;
        boolean defaults = config.stores() == SimulationConfig.DEFAULT.stores()
                && config.techniciansPerStore() == SimulationConfig.DEFAULT.techniciansPerStore();
        for (int store = 0; store < config.stores(); store++) {
            int n = defaults ? STORE_TECHS[store] : config.techniciansPerStore();
            for (int k = 0; k < n; k++) {
                Tech tech = new Tech();
                tech.id = id;
                tech.storeId = store;
                tech.maxLoad = 5;
                tech.skill = new int[SERVICE_NAMES.length];
                // 每题一名技师有一个主攻服务（等级 3，能大幅折减维修时长 → 技能分 0.6），
                // 其余服务等级 1 或 2：同店 3 名技师主攻方向不同，只看技能（Baseline B）时各服务
                // 唯一主攻者自然轮转 → 技能项在服务之间不均衡，需靠负载/公平项补齐（Your 的优势来源）。
                int mainService = (id - 1) % SERVICE_NAMES.length;
                for (int s = 0; s < tech.skill.length; s++) {
                    tech.skill[s] = s == mainService ? 3 : (1 + (id + s) % 2);
                }
                tech.completed = new int[SERVICE_NAMES.length];
                techs.add(tech);
                id++;
            }
        }
        return techs;
    }

    private static List<StoreState> generateStores(SimulationConfig config, List<Tech> techs) {
        List<StoreState> stores = new ArrayList<>();
        for (int s = 0; s < config.stores(); s++) {
            stores.add(new StoreState(s, config.stockPerPart()));
        }
        for (Tech tech : techs) {
            stores.get(tech.storeId).techs.add(tech);
        }
        return stores;
    }

    // ---------------------------------------------------------------------
    // 指标聚合
    // ---------------------------------------------------------------------

    private static SimulationResult aggregate(Strategy strategy, List<Order> orders, List<Tech> techs,
                                              LocalDateTime windowStart, LocalDateTime windowEnd, long techBusy) {
        int noShows = 0;
        int finished = 0;
        int unfinished = 0;
        int abandoned = 0;
        int slaMet = 0;
        int slaBreached = 0;
        long overtimeSum = 0;
        int shortageCount = 0;
        int reworked = 0;
        List<Long> waits = new ArrayList<>();
        for (Order o : orders) {
            if (o.noShow) {
                noShows++;
                continue;
            }
            if (o.shortage) {
                shortageCount++;
            }
            if (o.phase == Phase.DONE) {
                finished++;
                waits.add((long) o.waitMinutes);
                if (o.slaMet) {
                    slaMet++;
                } else {
                    slaBreached++;
                    overtimeSum += o.overtimeMinutes;
                }
                if (o.reworked) {
                    reworked++;
                }
            } else if (o.phase == Phase.ABANDONED) {
                abandoned++;
            } else {
                unfinished++;
            }
        }
        int validOrders = orders.size() - noShows;
        int completed = slaMet + slaBreached;
        double avgWait = waits.isEmpty() ? 0.0 : round1(waits.stream().mapToLong(Long::longValue).sum() / (double) waits.size());
        double p95Wait = round1(percentile95(waits));
        double slaRate = completed == 0 ? 0.0 : round1(slaMet * 100.0 / completed);
        double avgOvertime = slaBreached == 0 ? 0.0 : round1(overtimeSum / (double) slaBreached);
        long totalBusinessMinutes = BusinessCalendar.businessMinutesBetween(windowStart, windowEnd) + 1;
        double utilization = techs.isEmpty() ? 0.0
                : Math.min(100.0, round1(techBusy * 100.0 / (techs.size() * (double) totalBusinessMinutes)));
        double gini = averageWeeklyGini(orders, techs);
        double shortageRate = validOrders == 0 ? 0.0 : round1(shortageCount * 100.0 / validOrders);
        double firstTimeFix = finished == 0 ? 0.0 : round1((finished - reworked) * 100.0 / finished);
        double noShowRate = orders.isEmpty() ? 0.0 : round1(noShows * 100.0 / orders.size());

        SimulationResult result = new SimulationResult(strategy, orders.size(), noShows, validOrders, finished,
                unfinished + abandoned, avgWait, p95Wait, slaMet, slaBreached, slaRate, avgOvertime, utilization,
                gini, shortageCount, shortageRate, firstTimeFix, noShowRate);
        return result.withAbandoned(abandoned, validOrders == 0 ? 0.0 : round1(abandoned * 100.0 / validOrders));
    }

    private static double percentile95(List<Long> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compareTo);
        int index = (int) Math.ceil(sorted.size() * 0.95) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    /** 按自然周统计每名技师的派单数（只算派过单的工单），逐周算 Gini 取平均。 */
    private static double averageWeeklyGini(List<Order> orders, List<Tech> techs) {
        Map<LocalDate, Map<Integer, Integer>> perWeek = new HashMap<>();
        for (Order o : orders) {
            if (o.noShow || o.technicianId == 0 || o.startAt == null) {
                continue;
            }
            LocalDate date = o.startAt.toLocalDate();
            LocalDate weekStart = date.minusDays(date.getDayOfWeek().getValue() - 1L);
            perWeek.computeIfAbsent(weekStart, k -> new HashMap<>())
                    .merge(o.technicianId, 1, Integer::sum);
        }
        if (perWeek.isEmpty()) {
            return 0.0;
        }
        double sum = 0;
        int weeks = 0;
        for (Map<Integer, Integer> week : perWeek.values()) {
            List<Integer> counts = new ArrayList<>();
            long total = 0;
            for (Tech tech : techs) {
                int c = week.getOrDefault(tech.id, 0);
                counts.add(c);
                total += c;
            }
            if (total >= 5) {
                sum += gini(counts);
                weeks++;
            }
        }
        return weeks == 0 ? 0.0 : Math.round((sum / weeks) * 1000.0) / 1000.0;
    }

    private static double gini(List<Integer> values) {
        int n = values.size();
        long sum = 0;
        for (int v : values) {
            sum += v;
        }
        if (n == 0 || sum == 0) {
            return 0;
        }
        List<Integer> sorted = new ArrayList<>(values);
        sorted.sort(Integer::compareTo);
        double weighted = 0;
        for (int i = 0; i < n; i++) {
            weighted += (2.0 * (i + 1) - n - 1) * sorted.get(i);
        }
        return Math.round(weighted / (n * (double) sum) * 1000.0) / 1000.0;
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    // ---------------------------------------------------------------------
    // 内部状态
    // ---------------------------------------------------------------------

    enum Phase { NEW, PENDING, WORKING, WAITING_PARTS, DONE, ABANDONED }

    static final class Order {
        int id;
        String orderNo;
        LocalDateTime createdAt;
        LocalDateTime promisedAt;
        LocalDateTime dueAt;
        LocalDateTime effectiveDueAt;
        int storeId;
        int serviceIndex;
        int slaHours;
        int totalRepairMinutes;
        String priority;
        boolean noShow;
        boolean needPart;
        double reworkRoll;

        StoreState store;
        Phase phase = Phase.NEW;
        boolean shortage;
        boolean partConsumed;
        boolean reworked;
        boolean slaMet;
        boolean assignedOnce;
        boolean repairStage;
        int technicianId;
        LocalDateTime waitingSince;
        LocalDateTime startAt;
        LocalDateTime diagnosisStartAt;
        LocalDateTime diagnosisEndsAt;
        LocalDateTime repairEndsAt;
        LocalDateTime blockedUntil;
        LocalDateTime pausedAt;
        LocalDateTime finishedAt;
        int repairRemaining;
        int waitMinutes;
        long overtimeMinutes;
        Tech assignedTech;
    }

    static final class Tech {
        int id;
        int storeId;
        int maxLoad;
        int busyCount;
        long assignedTotal;
        int[] skill;
        int[] completed;
        LocalDateTime lastAssignedAt;
    }

    static final class StoreState {
        final int storeId;
        final List<Tech> techs = new ArrayList<>();
        final Map<Integer, Integer> stock = new HashMap<>();
        final List<Order> pending = new ArrayList<>();
        LocalDateTime restockAt;
        int restockPart;

        StoreState(int storeId, int stockPerPart) {
            this.storeId = storeId;
            for (int p = 0; p < SERVICE_NAMES.length; p++) {
                stock.put(p, stockPerPart);
            }
        }

        /** 排队超过 {@link #ABANDON_MINUTES} 营业分钟仍未开始诊断的顾客流失。 */
        void abandonOverdue(LocalDateTime now) {
            for (int i = pending.size() - 1; i >= 0; i--) {
                Order waiting = pending.get(i);
                if (BusinessCalendar.businessMinutesBetween(waiting.waitingSince, now) >= ABANDON_MINUTES) {
                    pending.remove(i);
                    waiting.phase = Phase.ABANDONED;
                    waiting.finishedAt = now;
                }
            }
        }

        /** 每日打烊时门店补到满库存（上限 3×stockPerPart），避免库存跨天无限累积。 */
        void topUpAtClose(LocalDateTime now, SimulationConfig config) {
            if (now.getHour() == BusinessClock.CLOSE_HOUR - 1 && now.getMinute() == 59) {
                int shelf = config.stockPerPart() * SHELF_MULTIPLIER;
                for (int p = 0; p < SERVICE_NAMES.length; p++) {
                    if (stock.get(p) < shelf) {
                        stock.put(p, shelf);
                    }
                }
            }
        }

        void triggerRestock(LocalDateTime now, SimulationConfig config, int part) {
            restockAt = BusinessCalendar.addBusinessMinutes(now,
                    (long) config.restockLeadMinutes() + PART_LEAD_MINUTES[part]);
            restockPart = part;
        }

        void restock(LocalDateTime now, SimulationConfig config) {
            if (restockAt != null && !restockAt.isAfter(now)) {
                if (config.stockPerPart() > 0) {
                    int p = restockPart % SERVICE_NAMES.length;
                    stock.put(p, stock.getOrDefault(p, 0) + config.stockPerPart());
                    int shelf = config.stockPerPart() * SHELF_MULTIPLIER;
                    for (int i = 0; i < SERVICE_NAMES.length; i++) {
                        stock.put(i, Math.min(shelf, stock.get(i)));
                    }
                }
                restockAt = null;
            }
        }
    }
}
