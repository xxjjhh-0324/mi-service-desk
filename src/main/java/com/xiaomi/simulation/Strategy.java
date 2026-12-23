package com.xiaomi.simulation;

/**
 * 仿真对比策略（规格 §11.2 / §11.4）。
 * 每个策略只描述「派单/排队/备件预检」三件事，工单流与技师技能由同一随机种子生成，保证策略间唯一差异是策略本身。
 */
public enum Strategy {

    /** Baseline A：先到先得 / 人工派单——空闲技师按工号升序，队列按创建时间，无备件预检。 */
    BASELINE_A("Baseline A · 先到先得", "先到先得 / 人工派单，无备件预检") {
        @Override
        public boolean usesSkill() {
            return false;
        }
    },

    /** Baseline B：只看技能匹配，队列按创建时间，无备件预检。 */
    BASELINE_B("Baseline B · 只看技能", "技能匹配打分（只看技能），无备件预检") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    },

    /** Your：技能 + 负载 + 公平 + SLA + 备件预检。 */
    YOURS("Your · 完整策略", "技能 + 负载 + 公平 + SLA + 备件预检") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    },

    /** 消融：去掉 SLA 项（SLA 权重 0，排队仍用创建时间顺序）。 */
    YOURS_NO_SLA("消融 · 去掉 SLA 项", "去掉 SLA 项，权重其余不变，无 aging 队列") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    },

    /** 消融：去掉公平项（公平权重 0）。 */
    YOURS_NO_FAIRNESS("消融 · 去掉公平项", "去掉公平项，其余不变") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    },

    /** 消融：去掉备件检查（不做诊断预检，缺件时技师占位等待，备件权重 0）。 */
    YOURS_NO_PARTS("消融 · 去掉备件检查", "去掉备件预检与备件权重，其余不变") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    },

    /** 可选 C：Your + 更强 waiting aging（agingCap=6）。 */
    YOURS_AGING6("可选 C · Your + aging 6", "Your 基础上队列 aging 上限 6") {
        @Override
        public boolean usesSkill() {
            return true;
        }
    };

    private final String label;
    private final String description;

    Strategy(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    /** 是否使用技能/评分选择技师；false 表示先到先得的空闲置技师。 */
    public boolean usesSkill() {
        return true;
    }

    /**
     * 是否做「备件预检」：
     * 有预检 → 派单前若该单需要备件且库存不足（补货未到）则跳过，不占技师；诊断时若仍异常缺件转 WAITING_PARTS（暂停 SLA、释放技师）。
     * 无预检 → 派单/诊断不做备件检查，诊断后才暴露缺件，技师占位阻塞到补货到达（Baseline A/B 与「去掉备件检查」消融）。
     */
    public boolean checksPartsOnDiagnosis() {
        return this == YOURS || this == YOURS_NO_SLA || this == YOURS_NO_FAIRNESS || this == YOURS_AGING6;
    }

    /** 排队顺序是否使用 QueueRanker（优先级 + aging + EDD + 创建时间）；否则按创建时间先到先得。 */
    public boolean usesQueueRanker() {
        return this != BASELINE_A && this != BASELINE_B && this != YOURS_NO_SLA;
    }

    /**
     * 每名技师同时挂单上限：人工先到先得（Baseline A）一次只挂一单（不超载、不做多单并行）；
     * 自动派单其余策略允许同时挂 2 单（先诊断一单再并行维修），以对冲诊断段占用。
     */
    public int maxConcurrentPerTech() {
        return this == BASELINE_A ? 1 : 2;
    }

    /** 队列 aging 上限。 */
    public int agingCap() {
        return this == YOURS_AGING6 ? 6 : 2;
    }

    /**
     * 派单评分权重；Baseline A 不走评分返回 null。
     * Your = 规格默认权重（技能 .35 / 负载 .25 / 公平 .15 / SLA .15 / 备件 .10）。
     * 各消融只改自己那一项：NO_SLA 把 SLA 置 0、NO_FAIRNESS 把公平置 0、NO_PARTS 把备件置 0。
     */
    public com.xiaomi.model.DispatchWeights weights() {
        return switch (this) {
            case BASELINE_A -> null;
            case BASELINE_B -> new com.xiaomi.model.DispatchWeights(1.0, 0.0, 0.0, 0.0, 0.0);
            case YOURS -> com.xiaomi.model.DispatchWeights.DEFAULT;
            case YOURS_NO_SLA -> new com.xiaomi.model.DispatchWeights(0.35, 0.25, 0.15, 0.0, 0.10);
            case YOURS_NO_FAIRNESS -> new com.xiaomi.model.DispatchWeights(0.35, 0.25, 0.0, 0.15, 0.10);
            case YOURS_NO_PARTS -> new com.xiaomi.model.DispatchWeights(0.35, 0.25, 0.15, 0.15, 0.0);
            case YOURS_AGING6 -> com.xiaomi.model.DispatchWeights.DEFAULT;
        };
    }
}
