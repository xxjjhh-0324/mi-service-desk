package com.xiaomi.model;

/**
 * 对外返回的工单，已带工单号和门店、服务、顾客、技师名称。
 * 工单号按 WO-yyMM-四位序号 生成，由 id 与创建时间推算。
 * slaDueAt / slaPausedMinutes / slaHours 供前端展示 SLA 倒计时（BR-06）。
 */
public record WorkOrderView(long id, String orderNo, Long appointmentId,
                            long storeId, String storeName,
                            Long serviceTypeId, String serviceName,
                            long customerId, String customerName,
                            Long technicianId, String technicianName,
                            String status, String priority,
                            String startedAt, String finishedAt,
                            String createdAt, String updatedAt,
                            String slaDueAt, int slaPausedMinutes, Integer slaHours) {
}
