package com.xiaomi.dispatch;

import com.xiaomi.model.QueueOrder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 排队规则（需求规格 BR-05）：纯函数，不碰数据库和 Servlet。
 * 优先级底分 REWORK 3 > URGENT 2 > NORMAL 1；等待 aging 每满 30 分钟 +1，上限 agingCap（默认 2，settings 可配）。
 * 同分按承诺时间 EDD 升序（没填的排最后），再按创建时间升序，最后按工单号升序。
 */
public final class QueueRanker {

    public static final int DEFAULT_AGING_CAP = 2;

    private QueueRanker() {
    }

    /** 排好序的一条：有效分、已等待分钟数、名次（从 1 开始）。 */
    public record Entry(QueueOrder order, int score, int waitingMinutes, int position) {
    }

    public static List<Entry> rank(List<QueueOrder> orders, LocalDateTime now, int agingCap) {
        int cap = Math.max(0, agingCap);
        List<Entry> entries = new ArrayList<>();
        for (QueueOrder order : orders) {
            long waiting = Math.max(0, Duration.between(order.createdAt(), now).toMinutes());
            int aging = (int) Math.min(cap, waiting / 30);
            entries.add(new Entry(order, priorityScore(order.priority()) + aging, (int) waiting, 0));
        }
        entries.sort(Comparator.comparingInt(Entry::score).reversed()
                .thenComparing(entry -> entry.order().promisedAt() == null ? LocalDateTime.MAX : entry.order().promisedAt())
                .thenComparing(entry -> entry.order().createdAt())
                .thenComparingLong(entry -> entry.order().id()));
        List<Entry> ranked = new ArrayList<>();
        int position = 1;
        for (Entry entry : entries) {
            ranked.add(new Entry(entry.order(), entry.score(), entry.waitingMinutes(), position++));
        }
        return ranked;
    }

    private static int priorityScore(String priority) {
        if ("REWORK".equals(priority)) {
            return 3;
        }
        if ("URGENT".equals(priority)) {
            return 2;
        }
        return 1;
    }
}