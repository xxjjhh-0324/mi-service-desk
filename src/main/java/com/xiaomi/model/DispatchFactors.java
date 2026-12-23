package com.xiaomi.model;

/**
 * 派单建议里一名技师各因子的得分，每个因子 0–1。
 */
public record DispatchFactors(double skill, double load, double fairness, double sla, double parts) {
}