package com.xiaomi.model;

/**
 * 工单备件一行（order_part JOIN part），对外返回。
 */
public record OrderPartView(long id, long orderId, long partId, String sku, String name,
                            int qty, String status, String createdAt) {
}