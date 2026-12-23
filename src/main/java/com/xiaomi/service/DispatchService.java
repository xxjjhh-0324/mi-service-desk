package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.DispatchSuggestion;
import com.xiaomi.model.WorkOrderView;

/** 派单服务接口（BR-04 / BR-05 / FR-M-02 / FR-M-03），实现见 DispatchServiceImpl。 */
public interface DispatchService {

    /** 派单建议：五因子评分排名 + 本店排队排位。 */
    DispatchSuggestion suggest(CurrentUser user, long orderId);

    /**
     * 派单/改派：technicianId 为 null 走自动派单（取评分第一），否则手动派单（必须填 reason）。
     * 返回更新后的工单。
     */
    WorkOrderView assign(CurrentUser user, long orderId, Long technicianId, String reason);
}