package com.xiaomi.service;

import java.time.LocalDateTime;

/** SLA 服务接口（BR-06 / FR-S-01），实现见 SlaServiceImpl。 */
public interface SlaService {

    /** 建单时算 SLA 截止：创建时间 + 策略小时数（按营业时间累加）；算不出返回 null。 */
    LocalDateTime dueAt(Long serviceTypeId, String priority, LocalDateTime createdAt);

    /** 等待备件是否暂停计时（默认暂停，sla_policy 可配）。 */
    boolean pausesOnWaitingParts(Long serviceTypeId, String priority);

    /** FR-S-01：每 60 秒扫描，剩余 ≤20% 写 SLA_WARN、已超时写 SLA_BREACH（每档每单只写一次），返回本次新写事件数。 */
    int scan();
}