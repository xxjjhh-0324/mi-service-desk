package com.xiaomi.model;

import java.util.Set;

/**
 * 工单状态，与数据库 work_order.status 一致。
 * 流转表见需求规格 3.3；取消只允许在 CREATED / ASSIGNED 阶段（进入诊断后不可取消）。
 */
public enum WorkOrderStatus {
    CREATED,
    ASSIGNED,
    DIAGNOSING,
    REPAIRING,
    WAITING_PARTS,
    COMPLETED,
    PICKED_UP,
    CLOSED,
    CANCELLED;

    /** 允许流转到的下一组状态。 */
    public Set<WorkOrderStatus> next() {
        return switch (this) {
            case CREATED -> Set.of(ASSIGNED, CANCELLED);
            case ASSIGNED -> Set.of(DIAGNOSING, CANCELLED);
            case DIAGNOSING -> Set.of(REPAIRING, WAITING_PARTS);
            case WAITING_PARTS -> Set.of(REPAIRING);
            case REPAIRING -> Set.of(COMPLETED);
            case COMPLETED -> Set.of(PICKED_UP);
            case PICKED_UP -> Set.of(CLOSED);
            case CLOSED, CANCELLED -> Set.of();
        };
    }

    /** 终态：不能再流转。 */
    public boolean terminal() {
        return next().isEmpty();
    }
}
