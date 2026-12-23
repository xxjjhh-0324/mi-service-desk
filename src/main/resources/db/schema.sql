-- mi-service-desk 数据库结构（M0）
-- 用法：mysql -u root -p < schema.sql
-- MySQL 8.0，InnoDB，utf8mb4。脚本可重复执行（CREATE TABLE IF NOT EXISTS）。
-- 字段、枚举、唯一约束与索引来自需求规格 6.1–6.4；不建外键，关联在代码里保证。

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS mi_service_desk
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

USE mi_service_desk;

-- 用户：顾客、前台、技师、店长、管理员
CREATE TABLE IF NOT EXISTS `user` (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(50)  NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  display_name  VARCHAR(50)  NOT NULL,
  role          ENUM('CUSTOMER','FRONT_DESK','TECHNICIAN','MANAGER','ADMIN') NOT NULL,
  active        TINYINT(1)   NOT NULL DEFAULT 1,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户';

-- 门店
CREATE TABLE IF NOT EXISTS store (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  name         VARCHAR(50)  NOT NULL,
  address      VARCHAR(200) NOT NULL,
  open_time    TIME         NOT NULL,
  close_time   TIME         NOT NULL,
  slot_minutes INT          NOT NULL DEFAULT 30,
  active       TINYINT(1)   NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店';

-- 服务类型：屏幕、电池、软件、主板、进水
CREATE TABLE IF NOT EXISTS service_type (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  name         VARCHAR(50) NOT NULL,
  duration_min INT         NOT NULL,
  sla_hours    INT         NOT NULL,
  active       TINYINT(1)  NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  UNIQUE KEY uk_service_type_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='服务类型';

-- 门店时段：容量与已约数
CREATE TABLE IF NOT EXISTS store_slot (
  id         BIGINT   NOT NULL AUTO_INCREMENT,
  store_id   BIGINT   NOT NULL,
  slot_start DATETIME NOT NULL,
  capacity   INT      NOT NULL,
  booked     INT      NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_slot (store_id, slot_start),
  KEY idx_store_slot_start (slot_start),
  CONSTRAINT chk_store_slot_booked CHECK (booked >= 0 AND booked <= capacity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店时段';

-- 预约：request_id 用于防重复提交
CREATE TABLE IF NOT EXISTS appointment (
  id               BIGINT      NOT NULL AUTO_INCREMENT,
  user_id          BIGINT      NOT NULL,
  store_id         BIGINT      NOT NULL,
  service_type_id  BIGINT      NOT NULL,
  slot_start       DATETIME    NOT NULL,
  duration_min     INT         NOT NULL,
  status           ENUM('BOOKED','CHECKED_IN','CANCELLED','NO_SHOW','CLOSED') NOT NULL DEFAULT 'BOOKED',
  note             VARCHAR(500) NULL,
  request_id       VARCHAR(64) NULL,
  created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_appointment_request (request_id),
  KEY idx_appointment_store_slot (store_id, slot_start),
  KEY idx_appointment_user_created (user_id, created_at),
  KEY idx_appointment_user_status (user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='预约';

-- 工单：version 为乐观锁
CREATE TABLE IF NOT EXISTS work_order (
  id                 BIGINT   NOT NULL AUTO_INCREMENT,
  appointment_id     BIGINT   NULL,
  store_id           BIGINT   NOT NULL,
  customer_id        BIGINT   NOT NULL,
  service_type_id    BIGINT   NULL,
  technician_id      BIGINT   NULL,
  status             ENUM('CREATED','ASSIGNED','DIAGNOSING','REPAIRING','WAITING_PARTS','COMPLETED','PICKED_UP','CLOSED','CANCELLED') NOT NULL DEFAULT 'CREATED',
  priority           ENUM('NORMAL','URGENT','REWORK') NOT NULL DEFAULT 'NORMAL',
  promised_at        DATETIME NULL,
  started_at         DATETIME NULL,
  finished_at        DATETIME NULL,
  sla_due_at         DATETIME NULL,
  sla_paused_minutes INT      NOT NULL DEFAULT 0,
  version            INT      NOT NULL DEFAULT 0,
  created_at         DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at         DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_work_order_status_sla (status, sla_due_at),
  KEY idx_work_order_tech_status (technician_id, status),
  KEY idx_work_order_store_created (store_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工单';

-- 工单事件：状态流转、派单、SLA 预警与超时、备件
CREATE TABLE IF NOT EXISTS work_order_event (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  order_id    BIGINT      NOT NULL,
  event_type  ENUM('STATUS','ASSIGN','SLA_WARN','SLA_BREACH','PART') NOT NULL,
  from_status VARCHAR(20) NULL,
  to_status   VARCHAR(20) NULL,
  actor_id    BIGINT      NULL,
  note        VARCHAR(500) NULL,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_work_order_event_order_created (order_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工单事件';

-- 技师：max_load 为同时在手工单上限，last_assigned_at 用于公平性
CREATE TABLE IF NOT EXISTS technician (
  id               BIGINT      NOT NULL AUTO_INCREMENT,
  user_id          BIGINT      NOT NULL,
  store_id         BIGINT      NOT NULL,
  display_name     VARCHAR(50) NOT NULL,
  active           TINYINT(1)  NOT NULL DEFAULT 1,
  max_load         INT         NOT NULL DEFAULT 5,
  last_assigned_at DATETIME    NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_technician_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技师';

-- 技师技能
CREATE TABLE IF NOT EXISTS technician_skill (
  technician_id    BIGINT NOT NULL,
  service_type_id  BIGINT NOT NULL,
  level            INT    NOT NULL DEFAULT 1,
  PRIMARY KEY (technician_id, service_type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技师技能';

-- 备件
CREATE TABLE IF NOT EXISTS part (
  id   BIGINT       NOT NULL AUTO_INCREMENT,
  sku  VARCHAR(50)  NOT NULL,
  name VARCHAR(100) NOT NULL,
  unit VARCHAR(20)  NOT NULL DEFAULT '个',
  PRIMARY KEY (id),
  UNIQUE KEY uk_part_sku (sku)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='备件';

-- 门店备件库存：reserved 为已预留未消耗
CREATE TABLE IF NOT EXISTS part_stock (
  id       BIGINT NOT NULL AUTO_INCREMENT,
  store_id BIGINT NOT NULL,
  part_id  BIGINT NOT NULL,
  qty      INT    NOT NULL DEFAULT 0,
  reserved INT    NOT NULL DEFAULT 0,
  version  INT    NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_part_stock (store_id, part_id),
  CONSTRAINT chk_part_stock_qty CHECK (qty >= 0 AND reserved >= 0 AND reserved <= qty)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店备件库存';

-- 工单备件：预留、消耗、释放
CREATE TABLE IF NOT EXISTS order_part (
  id         BIGINT   NOT NULL AUTO_INCREMENT,
  order_id   BIGINT   NOT NULL,
  part_id    BIGINT   NOT NULL,
  qty        INT      NOT NULL,
  status     ENUM('RESERVED','CONSUMED','RELEASED') NOT NULL DEFAULT 'RESERVED',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_order_part_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工单备件';

-- 评价：每单一条，1–5 星
CREATE TABLE IF NOT EXISTS feedback (
  id         BIGINT   NOT NULL AUTO_INCREMENT,
  order_id   BIGINT   NOT NULL,
  rating     TINYINT  NOT NULL,
  comment    VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_feedback_order (order_id),
  CONSTRAINT chk_feedback_rating CHECK (rating BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评价';

-- SLA 策略：按服务类型与优先级给出时限
CREATE TABLE IF NOT EXISTS sla_policy (
  id                     BIGINT NOT NULL AUTO_INCREMENT,
  service_type_id        BIGINT NOT NULL,
  priority               ENUM('NORMAL','URGENT','REWORK') NOT NULL,
  hours                  INT    NOT NULL,
  pause_on_waiting_parts TINYINT(1) NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  UNIQUE KEY uk_sla_policy (service_type_id, priority)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SLA 策略';

-- 节假日（P2）
CREATE TABLE IF NOT EXISTS holiday (
  id           BIGINT      NOT NULL AUTO_INCREMENT,
  holiday_date DATE        NOT NULL,
  name         VARCHAR(50) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_holiday_date (holiday_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='节假日';

-- 系统设置：派单权重等开关（P1）
CREATE TABLE IF NOT EXISTS settings (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  setting_key   VARCHAR(50)  NOT NULL,
  setting_value VARCHAR(500) NOT NULL,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_settings_key (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统设置';
