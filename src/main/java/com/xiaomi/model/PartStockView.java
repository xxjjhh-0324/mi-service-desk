package com.xiaomi.model;

/**
 * 门店备件库存快照（part JOIN part_stock），用于校验与提示。
 */
public record PartStockView(long partId, String sku, String name, int qty, int reserved) {

    /** 可用量 = qty - reserved。 */
    public int available() {
        return qty - reserved;
    }
}