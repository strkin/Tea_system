-- 共享茶室包厢计时收费系统 数据库结构（MySQL 8.0）
CREATE TABLE IF NOT EXISTS t_staff (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(30) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  staff_name VARCHAR(30) NOT NULL,
  role VARCHAR(20) NOT NULL COMMENT 'STORE_MANAGER / CLERK',
  phone VARCHAR(20) NULL,
  status TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='员工表';

CREATE TABLE IF NOT EXISTS t_member (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  phone VARCHAR(20) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  nickname VARCHAR(50) NOT NULL,
  member_level TINYINT NOT NULL DEFAULT 1,
  discount_rate DECIMAL(4,2) NOT NULL DEFAULT 1.00,
  principal_balance DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  gift_balance DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  gift_expire_at DATETIME NULL,
  status TINYINT NOT NULL DEFAULT 1,
  no_show_count INT NOT NULL DEFAULT 0 COMMENT '累计爽约次数',
  blacklist_until DATETIME NULL COMMENT '预订限制截止时间，空表示正常',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员表';

CREATE TABLE IF NOT EXISTS t_room (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  room_no VARCHAR(20) NOT NULL UNIQUE,
  room_name VARCHAR(50) NOT NULL,
  room_type VARCHAR(20) NOT NULL,
  capacity INT NOT NULL,
  equipment VARCHAR(255) NULL,
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0空闲 1订厢锁定 2在用 3维护中',
  sort_no INT NOT NULL DEFAULT 0,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='包厢表';

CREATE TABLE IF NOT EXISTS t_price_rule (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  room_id BIGINT NOT NULL,
  day_type TINYINT NOT NULL COMMENT '1工作日 2周末 3节假日',
  period_type TINYINT NOT NULL COMMENT '1闲时 2忙时',
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  unit_price DECIMAL(10,2) NOT NULL,
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  status TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_price_room (room_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分时单价规则表';

CREATE TABLE IF NOT EXISTS t_package_rule (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  room_id BIGINT NOT NULL,
  package_hours DECIMAL(4,1) NOT NULL,
  package_price DECIMAL(10,2) NOT NULL,
  step_minutes INT NOT NULL DEFAULT 30,
  step_price DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  start_price DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  min_spend DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  status TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_package_room (room_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='包段与阶梯规则表';

CREATE TABLE IF NOT EXISTS t_booking (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  booking_no VARCHAR(32) NOT NULL UNIQUE,
  member_id BIGINT NOT NULL,
  room_id BIGINT NOT NULL,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  use_package TINYINT NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待支付 1已支付 2已核销 3已完成 4已取消 5已爽约',
  total_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  paid_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  pay_method TINYINT NULL COMMENT '1在线 2储值',
  deposit_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  entry_code VARCHAR(64) NOT NULL,
  refund_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  cancel_reason VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_booking_room_time (room_id, start_time, end_time),
  KEY idx_booking_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订厢单表';

CREATE TABLE IF NOT EXISTS t_booking_slot (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  booking_id BIGINT NOT NULL,
  room_id BIGINT NOT NULL,
  slot_start DATETIME NOT NULL,
  slot_minutes INT NOT NULL DEFAULT 30,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_room_slot (room_id, slot_start),
  KEY idx_slot_booking (booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订厢时段占位表';

CREATE TABLE IF NOT EXISTS t_usage_session (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  session_no VARCHAR(32) NOT NULL UNIQUE,
  booking_id BIGINT NOT NULL,
  room_id BIGINT NOT NULL,
  member_id BIGINT NOT NULL,
  checkin_time DATETIME NOT NULL,
  billing_start_time DATETIME NOT NULL,
  expected_release_time DATETIME NOT NULL,
  checkout_time DATETIME NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1使用中 2临时离场 3待结算 4已结算 5已超时',
  transfer_minutes INT NOT NULL DEFAULT 0,
  transfer_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_session_booking (booking_id),
  KEY idx_session_room_status (room_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计时记录表';

CREATE TABLE IF NOT EXISTS t_session_event (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  session_id BIGINT NOT NULL,
  event_type VARCHAR(20) NOT NULL,
  event_time DATETIME NOT NULL,
  from_room_id BIGINT NULL,
  to_room_id BIGINT NULL,
  operator_id BIGINT NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_event_session (session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计时状态流水表';

CREATE TABLE IF NOT EXISTS t_bill (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  bill_no VARCHAR(32) NOT NULL UNIQUE,
  session_id BIGINT NOT NULL,
  booking_id BIGINT NOT NULL,
  member_id BIGINT NOT NULL,
  original_amount DECIMAL(10,2) NOT NULL,
  member_discount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  coupon_discount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  manual_discount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  adjust_reason VARCHAR(255) NULL,
  adjust_by BIGINT NULL,
  payable_amount DECIMAL(10,2) NOT NULL,
  paid_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  pay_method TINYINT NULL COMMENT '1在线 2储值 3组合',
  pay_status TINYINT NOT NULL DEFAULT 0 COMMENT '0待支付 1已支付 2已退款',
  settled_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_bill_session (session_id),
  KEY idx_bill_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='账单表';

CREATE TABLE IF NOT EXISTS t_billing_segment (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  bill_id BIGINT NOT NULL,
  session_id BIGINT NOT NULL,
  segment_type TINYINT NOT NULL COMMENT '1分时 2包段 3阶梯 4起步价补差 5换厢结转',
  segment_start DATETIME NULL,
  segment_end DATETIME NULL,
  period_type TINYINT NULL,
  unit_price DECIMAL(10,2) NULL,
  duration_minutes INT NOT NULL DEFAULT 0,
  amount DECIMAL(10,2) NOT NULL,
  sort_no INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_seg_bill (bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计费明细表';

CREATE TABLE IF NOT EXISTS t_wallet_transaction (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  txn_no VARCHAR(32) NOT NULL UNIQUE,
  member_id BIGINT NOT NULL,
  txn_type TINYINT NOT NULL COMMENT '1充值 2赠送 3消费 4退款',
  amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  gift_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  principal_after DECIMAL(10,2) NOT NULL,
  gift_after DECIMAL(10,2) NOT NULL,
  bill_id BIGINT NULL,
  booking_id BIGINT NULL,
  operator_id BIGINT NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_wallet_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='储值流水表';

CREATE TABLE IF NOT EXISTS t_tea_storage (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  member_id BIGINT NOT NULL,
  can_no VARCHAR(30) NOT NULL UNIQUE,
  tea_name VARCHAR(50) NOT NULL,
  category VARCHAR(30) NOT NULL,
  total_grams DECIMAL(10,2) NOT NULL,
  remaining_grams DECIMAL(10,2) NOT NULL,
  storage_date DATE NOT NULL,
  shelf_life_days INT NOT NULL,
  expire_date DATE NOT NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1在存 2临期 3已取回 4已报损',
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_tea_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='存茶记录表';

CREATE TABLE IF NOT EXISTS t_tea_usage (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  storage_id BIGINT NOT NULL,
  member_id BIGINT NOT NULL,
  grams DECIMAL(10,2) NOT NULL,
  used_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  operator_id BIGINT NULL,
  session_id BIGINT NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_tea_usage_storage (storage_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='取用流水表';

CREATE TABLE IF NOT EXISTS t_operation_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  operator_id BIGINT NOT NULL,
  operator_role VARCHAR(20) NOT NULL,
  operation_type VARCHAR(40) NOT NULL,
  target_type VARCHAR(40) NOT NULL,
  target_id VARCHAR(64) NULL,
  detail VARCHAR(1000) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志表';

CREATE TABLE IF NOT EXISTS t_notification (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  receiver_type VARCHAR(10) NOT NULL COMMENT 'MEMBER 会员 / STAFF 员工',
  receiver_id BIGINT NOT NULL DEFAULT 0 COMMENT '会员ID；员工通知固定为 0 表示全体员工',
  type VARCHAR(30) NOT NULL COMMENT '通知类型',
  ref_key VARCHAR(80) NULL COMMENT '去重键，定时任务同一事件只通知一次',
  biz_type VARCHAR(20) NULL COMMENT '会话业务类型：BOOKING 订厢 / TEA 存茶 / WALLET 账户',
  biz_id BIGINT NULL COMMENT '会话业务对象主键',
  title VARCHAR(80) NOT NULL,
  content VARCHAR(500) NOT NULL,
  read_flag TINYINT NOT NULL DEFAULT 0 COMMENT '0未读 1已读',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_notify_dedupe (type, ref_key),
  KEY idx_notify_receiver (receiver_type, receiver_id, read_flag),
  KEY idx_notify_biz (biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内消息通知表';

CREATE TABLE IF NOT EXISTS t_coupon (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  coupon_code VARCHAR(32) NOT NULL UNIQUE,
  member_id BIGINT NOT NULL,
  coupon_name VARCHAR(50) NOT NULL,
  discount_type TINYINT NOT NULL COMMENT '1满减 2折扣',
  face_value DECIMAL(10,2) NOT NULL COMMENT '满减金额或折扣率（如 0.90）',
  min_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '使用门槛',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0未使用 1已使用 2已过期',
  valid_from DATETIME NOT NULL,
  valid_to DATETIME NOT NULL,
  used_bill_id BIGINT NULL,
  used_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_coupon_member (member_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券表';

CREATE TABLE IF NOT EXISTS t_sys_config (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  cfg_key VARCHAR(50) NOT NULL UNIQUE COMMENT '配置键',
  cfg_value VARCHAR(100) NOT NULL COMMENT '配置值（整数）',
  cfg_name VARCHAR(80) NOT NULL COMMENT '中文名称',
  cfg_unit VARCHAR(20) NULL COMMENT '单位',
  min_value INT NOT NULL DEFAULT 0 COMMENT '最小值',
  max_value INT NOT NULL DEFAULT 100000 COMMENT '最大值',
  sort_no INT NOT NULL DEFAULT 0 COMMENT '排序',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='业务规则配置表';

INSERT IGNORE INTO t_sys_config (cfg_key, cfg_value, cfg_name, cfg_unit, min_value, max_value, sort_no) VALUES
('unpaid_timeout_minutes', '15', '待支付超时自动取消', '分钟', 1, 120, 1),
('cancel_free_hours', '4', '全额退款需提前', '小时', 1, 72, 2),
('cancel_half_hours', '2', '半额退款需提前', '小时', 1, 72, 3),
('cancel_half_ratio', '50', '半额档退款比例', '%', 0, 100, 4),
('start_remind_minutes', '30', '开场前提醒', '分钟', 1, 240, 5),
('release_remind_minutes', '15', '释放前提醒', '分钟', 1, 120, 6),
('noshow_grace_minutes', '30', '迟到保留时长', '分钟', 5, 180, 7),
('noshow_limit', '3', '爽约限制次数（0 为不限）', '次', 0, 20, 8),
('noshow_block_days', '7', '爽约限制预订时长', '天', 1, 90, 9);

CREATE TABLE IF NOT EXISTS t_chat_conversation (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  conv_type VARCHAR(16) NOT NULL COMMENT 'SERVICE 顾客↔客服 / INTERNAL 员工之间',
  member_id BIGINT NULL COMMENT 'SERVICE 会话对应的会员',
  staff_low_id BIGINT NULL COMMENT 'INTERNAL 会话中员工 id 较小的一方',
  staff_high_id BIGINT NULL COMMENT 'INTERNAL 会话中员工 id 较大的一方',
  last_content VARCHAR(255) NULL COMMENT '最后一条消息摘要',
  last_time DATETIME NULL COMMENT '最后一条消息时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_chat_service_member (member_id),
  UNIQUE KEY uk_chat_internal_pair (staff_low_id, staff_high_id),
  KEY idx_chat_last_time (last_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服/内部会话表';

CREATE TABLE IF NOT EXISTS t_chat_message (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  conversation_id BIGINT NOT NULL,
  sender_type VARCHAR(10) NOT NULL COMMENT 'MEMBER / STAFF',
  sender_id BIGINT NOT NULL,
  sender_name VARCHAR(50) NOT NULL,
  content VARCHAR(1000) NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_chat_msg_conv (conversation_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服会话消息表';

CREATE TABLE IF NOT EXISTS t_chat_read (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  conversation_id BIGINT NOT NULL,
  reader_type VARCHAR(10) NOT NULL COMMENT 'MEMBER / STAFF',
  reader_id BIGINT NOT NULL,
  last_read_message_id BIGINT NOT NULL DEFAULT 0,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_chat_read (conversation_id, reader_type, reader_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会话已读游标表';

CREATE TABLE IF NOT EXISTS t_member_openid (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  member_id BIGINT NOT NULL,
  openid VARCHAR(64) NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_member_openid_openid (openid),
  UNIQUE KEY uk_member_openid_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员微信小程序 openid 绑定表';

CREATE TABLE IF NOT EXISTS t_payment_order (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  pay_no VARCHAR(64) NOT NULL,
  biz_type VARCHAR(20) NOT NULL COMMENT 'BOOKING 订厢 / RECHARGE 储值充值',
  biz_id BIGINT NULL COMMENT '业务单 id（订厢单 id；充值为空）',
  member_id BIGINT NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  channel VARCHAR(16) NOT NULL COMMENT 'JSAPI 小程序支付 / NATIVE 扫码支付',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / CLOSED / FAILED / REFUNDED',
  prepay_id VARCHAR(128) NULL,
  code_url VARCHAR(512) NULL,
  transaction_id VARCHAR(64) NULL,
  payer_openid VARCHAR(64) NULL,
  paid_amount DECIMAL(10,2) NULL,
  paid_at DATETIME NULL,
  closed_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_pay_no (pay_no),
  KEY idx_pay_biz (biz_type, biz_id),
  KEY idx_pay_member (member_id),
  KEY idx_pay_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='统一支付订单表';

CREATE TABLE IF NOT EXISTS t_payment_refund (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  refund_no VARCHAR(64) NOT NULL,
  pay_no VARCHAR(64) NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PROCESSING' COMMENT 'PROCESSING / SUCCESS / FAILED',
  reason VARCHAR(255) NULL,
  refund_id VARCHAR(64) NULL COMMENT '微信退款单号',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_refund_no (refund_no),
  KEY idx_refund_pay (pay_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='支付退款记录表';

CREATE TABLE IF NOT EXISTS t_message_audit (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sender_type VARCHAR(10) NOT NULL COMMENT 'MEMBER 顾客 / STAFF 员工',
  sender_id BIGINT NOT NULL,
  sender_name VARCHAR(50) NULL,
  conversation_id BIGINT NULL,
  content VARCHAR(1000) NOT NULL COMMENT '被拦截的消息原文',
  category VARCHAR(30) NOT NULL COMMENT '违规类别',
  matched_term VARCHAR(60) NULL COMMENT '命中的敏感词/模式',
  warning VARCHAR(255) NOT NULL COMMENT '返回给发送者的警告文案',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_audit_time (created_at),
  KEY idx_audit_sender (sender_type, sender_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='消息审核拦截记录表';

CREATE TABLE IF NOT EXISTS t_tea_item (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  tea_code VARCHAR(20) NULL,
  tea_name VARCHAR(50) NOT NULL,
  category VARCHAR(20) NOT NULL,
  price DECIMAL(10,2) NOT NULL COMMENT '每份价格（元）',
  serving_grams DECIMAL(10,2) NOT NULL DEFAULT 8.00 COMMENT '每份克数',
  stock_grams DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '店内库存（克）',
  description VARCHAR(255) NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1上架 / 0下架',
  sort_no INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_tea_item_name (tea_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店内茶品与库存表';

CREATE TABLE IF NOT EXISTS t_tea_stock_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  item_id BIGINT NOT NULL,
  change_type TINYINT NOT NULL COMMENT '1入库 2售出 3报损 4盘点 5取消退回',
  change_grams DECIMAL(10,2) NOT NULL COMMENT '正为增加，负为减少',
  before_grams DECIMAL(10,2) NOT NULL,
  after_grams DECIMAL(10,2) NOT NULL,
  operator_type VARCHAR(10) NOT NULL COMMENT 'STAFF / MEMBER',
  operator_id BIGINT NULL,
  operator_name VARCHAR(50) NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_stock_item (item_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店内茶叶库存流水表';

CREATE TABLE IF NOT EXISTS t_tea_order (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_no VARCHAR(32) NOT NULL,
  member_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  item_name VARCHAR(50) NOT NULL,
  qty INT NOT NULL,
  serving_grams DECIMAL(10,2) NOT NULL,
  grams DECIMAL(10,2) NOT NULL,
  unit_price DECIMAL(10,2) NOT NULL,
  total_amount DECIMAL(10,2) NOT NULL,
  pay_method TINYINT NOT NULL DEFAULT 1 COMMENT '1在线支付 2余额支付',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1待出茶 2已出茶 3已取消',
  session_id BIGINT NULL,
  room_name VARCHAR(50) NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_tea_order_no (order_no),
  KEY idx_tea_order_member (member_id, id),
  KEY idx_tea_order_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='自助选茶订单表';

CREATE TABLE IF NOT EXISTS t_store_status (
  id BIGINT PRIMARY KEY,
  is_open TINYINT NOT NULL DEFAULT 1 COMMENT '1营业中 0店铺停业中',
  rest_reason VARCHAR(255) NULL COMMENT '停业原因',
  updated_by BIGINT NULL,
  updated_by_name VARCHAR(50) NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店铺营业状态表';
