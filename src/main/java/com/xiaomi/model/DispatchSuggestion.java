package com.xiaomi.model;

import java.util.List;

/**
 * 派单建议（GET /orders/{id}/dispatch-suggestion）。
 * suggested 为排第一的技师；没有候选时为 null 且 message 说明进入队列排队。
 */
public record DispatchSuggestion(long orderId, String orderNo, String status,
                                 Long serviceTypeId, String serviceName, String priority,
                                 DispatchWeights weights,
                                 CandidateView suggested,
                                 List<CandidateView> candidates,
                                 List<QueueEntry> queue,
                                 String message) {

    /** 一名候选技师：总分、各因子分、Top3 理由。 */
    public record CandidateView(long technicianId, String displayName, double score,
                                DispatchFactors factors, List<String> reasons) {
    }

    /** 门店排队中的工单及排位。 */
    public record QueueEntry(long orderId, String orderNo, String priority, int score, int waitingMinutes,
                             int position, String promisedAt, String createdAt) {
    }
}