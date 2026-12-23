package com.xiaomi.model;

/**
 * 对外返回的评价（FR-C-06）。一单一评，rating 为 1–5 的整数。
 */
public record FeedbackView(long id, long orderId, int rating, String comment, String createdAt) {
}
