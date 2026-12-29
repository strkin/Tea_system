-- 演示数据（幂等：显式主键 + INSERT IGNORE）
INSERT IGNORE INTO t_staff (id, username, password_hash, staff_name, role, phone, status) VALUES
(1, 'manager', '178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb', '店长', 'STORE_MANAGER', '13900000001', 1),
(2, 'clerk', '178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb', '店员小周', 'CLERK', '13900000002', 1),
(3, 'kefu', '178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb', '客服小林', 'CUSTOMER_SERVICE', '13900000003', 1);

INSERT IGNORE INTO t_member (id, phone, password_hash, nickname, member_level, discount_rate, principal_balance, gift_balance, gift_expire_at, status) VALUES
(1, '13800000001', '178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb', '张小明', 2, 0.90, 500.00, 50.00, '2027-12-31 23:59:59', 1),
(2, '13800000002', '178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb', '李小红', 1, 1.00, 0.00, 0.00, NULL, 1);

INSERT IGNORE INTO t_room (id, room_no, room_name, room_type, capacity, equipment, status, sort_no, remark) VALUES
(1, 'A101', '云溪', '小包', 4, '茶桌、茶具、空调、投影', 0, 1, '靠窗，适合2-4人'),
(2, 'A102', '竹影', '中包', 6, '茶桌、茶具、空调、电视', 0, 2, '适合4-6人'),
(3, 'A103', '松风', '大包', 10, '长茶桌、茶具、空调、投影、音响', 0, 3, '适合6-10人聚会');

INSERT IGNORE INTO t_price_rule (id, room_id, day_type, period_type, start_time, end_time, unit_price, effective_from, effective_to, status) VALUES
(1, 1, 1, 1, '08:00:00', '18:00:00', 48.00, '2026-01-01', NULL, 1),
(2, 1, 1, 2, '18:00:00', '23:00:00', 68.00, '2026-01-01', NULL, 1),
(3, 1, 1, 1, '23:00:00', '08:00:00', 38.00, '2026-01-01', NULL, 1),
(4, 1, 2, 2, '08:00:00', '23:00:00', 88.00, '2026-01-01', NULL, 1),
(5, 1, 2, 1, '23:00:00', '08:00:00', 48.00, '2026-01-01', NULL, 1),
(6, 2, 1, 1, '08:00:00', '18:00:00', 58.00, '2026-01-01', NULL, 1),
(7, 2, 1, 2, '18:00:00', '23:00:00', 78.00, '2026-01-01', NULL, 1),
(8, 2, 1, 1, '23:00:00', '08:00:00', 45.00, '2026-01-01', NULL, 1),
(9, 2, 2, 2, '08:00:00', '23:00:00', 98.00, '2026-01-01', NULL, 1),
(10, 2, 2, 1, '23:00:00', '08:00:00', 55.00, '2026-01-01', NULL, 1),
(11, 3, 1, 1, '08:00:00', '18:00:00', 68.00, '2026-01-01', NULL, 1),
(12, 3, 1, 2, '18:00:00', '23:00:00', 88.00, '2026-01-01', NULL, 1),
(13, 3, 1, 1, '23:00:00', '08:00:00', 50.00, '2026-01-01', NULL, 1),
(14, 3, 2, 2, '08:00:00', '23:00:00', 108.00, '2026-01-01', NULL, 1),
(15, 3, 2, 1, '23:00:00', '08:00:00', 60.00, '2026-01-01', NULL, 1);

INSERT IGNORE INTO t_package_rule (id, room_id, package_hours, package_price, step_minutes, step_price, start_price, min_spend, effective_from, status) VALUES
(1, 1, 4.0, 228.00, 30, 25.00, 58.00, 58.00, '2026-01-01', 1),
(2, 2, 4.0, 308.00, 30, 28.00, 68.00, 68.00, '2026-01-01', 1),
(3, 3, 4.0, 388.00, 30, 32.00, 88.00, 88.00, '2026-01-01', 1);

INSERT IGNORE INTO t_tea_storage (id, member_id, can_no, tea_name, category, total_grams, remaining_grams, storage_date, shelf_life_days, expire_date, status, remark) VALUES
(1, 1, 'C001', '武夷肉桂', '乌龙茶', 100.00, 90.00, '2026-12-01', 180, '2027-05-30', 1, '整罐寄存，每次取用登记克数');

INSERT IGNORE INTO t_tea_usage (id, storage_id, member_id, grams, used_at, operator_id, remark) VALUES
(1, 1, 1, 10.00, '2026-12-20 15:00:00', 2, '包厢品饮取用');
