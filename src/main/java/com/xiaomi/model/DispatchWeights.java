package com.xiaomi.model;

/**
 * 派单评分权重（需求规格 BR-04，0–1 归一化后加权求和，默认合计 1.0）。
 * 实际取值从 settings 表读取，缺省用 {@link #DEFAULT}。
 */
public record DispatchWeights(double skill, double load, double fairness, double sla, double parts) {

    public static final DispatchWeights DEFAULT = new DispatchWeights(0.35, 0.25, 0.15, 0.15, 0.10);
}