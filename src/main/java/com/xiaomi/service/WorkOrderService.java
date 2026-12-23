package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.WorkOrderEventView;
import com.xiaomi.model.WorkOrderView;

import java.util.List;

/** 工单服务接口，实现见 WorkOrderServiceImpl。 */
public interface WorkOrderService {

    /** walk-in 建单命令（FR-F-02）：到店顾客不经过预约直接建单。 */
    record WalkInCommand(long storeId, long customerId, long serviceTypeId, String priority, String note) {
    }

    WorkOrderView checkIn(CurrentUser user, long appointmentId);

    /** walk-in 建单：前台/店长/管理员为到店顾客直接建 CREATED 工单。 */
    WorkOrderView createWalkIn(CurrentUser user, WalkInCommand command);

    List<WorkOrderView> list(CurrentUser user, String statusText, Integer limit, Integer offset);

    /** 顾客自己的工单列表（进度页 FR-C-05），只对 CUSTOMER 开放。 */
    List<WorkOrderView> listMine(CurrentUser user);

    WorkOrderView detail(CurrentUser user, long id);

    List<WorkOrderEventView> timeline(CurrentUser user, long id);

    WorkOrderView transition(CurrentUser user, long id, String toText, String note);
}