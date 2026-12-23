package com.xiaomi.model;

/**
 * 对外返回的门店（FR-C-02），在 {@link Store} 基础上带备件提示。
 * shortageHint 为 true 表示该门店有备件可用量为 0，预约时给「可能缺件，到店确认」提示，不阻断预约（BR-07）。
 */
public record StoreView(long id, String name, String address, String openTime, String closeTime, int slotMinutes,
                        boolean shortageHint) {
}
