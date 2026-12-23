package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.OrderPartView;
import com.xiaomi.model.PartStockView;

import java.util.List;

/** 备件服务接口（BR-07 / FR-T-03），实现见 PartServiceImpl。 */
public interface PartService {

    /** 一次备件操作：RESERVE 预留 / CONSUME 消耗 / RELEASE 释放。 */
    record PartCommand(String action, Long partId, Integer qty, String note) {
    }

    /** 执行备件操作，返回该工单最新的备件记录列表。 */
    List<OrderPartView> operate(CurrentUser user, long orderId, PartCommand command);

    /** 门店备件库存列表（FR-M-07 查看库存 / FR-T-03 选件）；技师只能看本店。 */
    List<PartStockView> listStock(CurrentUser user, long storeId);

    /** 工单已发生的备件记录，员工或本单顾客可见。 */
    List<OrderPartView> listOrderParts(CurrentUser user, long orderId);
}