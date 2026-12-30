#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
演示数据增强（第二批）：为新增的 5 间包厢（C301 栖月 ~ C305 揽云）与 20 位会员（13800000011 ~ 13800000030）
补充演示数据（在 seed_demo_data.py 已执行的基础上运行）：

  - 2026-12-08 ~ 2026-12-30 新包厢的历史已完成订厢（计时 / 账单 / 计费分段 / 时段 / 会话事件）
  - 新会员（或混合）充值、余额消费及余额流水
  - 新包厢的未来已支付预订 8 单；今日新包厢正在计时 1 单（听泉）
  - 新会员存茶 6 罐（在存 / 临期 / 报损 / 盘点）
  - 优惠券：未使用 10 张、已使用 3 张、已过期 2 张
  - 3 位新会员的客服会话（含客服回复与未读状态）

前提：后端已启动，data.sql 已扩充至 10 间包厢、30 位会员。
幂等：历史订厢单号以 BE 开头作为标记，重复执行自动跳过。
用法：python scripts/seed_demo_data_more.py
"""
import os
import random
import sys
from datetime import date, datetime, timedelta

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import seed_demo_data as sd
from seed_demo_data import D, D0, GIFT, S, DT, NUM, INT, sql_query, sql_exec, api, login, max_id

ROOMS = [6, 7, 8, 9, 10]
NEW_MEMBERS = list(range(11, 31))
WALLET_MEMBERS = {12, 13, 14, 15, 16, 17, 18, 20, 21, 22, 24, 25, 26, 28, 30}
rng = random.Random(20261231)
MGR = ['']


def phone(mid):
    return '138%08d' % mid


def quote(room, member, s, e, use_pkg):
    return api('POST', '/bookings/quote', MGR[0], {
        'roomId': room, 'memberId': member,
        'startTime': s.strftime('%Y-%m-%d %H:%M:%S'),
        'endTime': e.strftime('%Y-%m-%d %H:%M:%S'),
        'usePackage': bool(use_pkg)})


def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass

    rooms = {int(r[0]): r[1] for r in sql_query('SELECT id, room_name FROM t_room')}
    phones = {int(r[0]): r[1] for r in sql_query('SELECT id, phone FROM t_member')}
    members = {int(r[0]): r[1] for r in sql_query('SELECT id, nickname FROM t_member')}
    if any(r not in rooms for r in ROOMS) or any(m not in members for m in NEW_MEMBERS):
        raise SystemExit('缺少新增的包厢（6~10）或会员（11~30），请先重启后端以执行 data.sql。')
    if int(sql_query("SELECT COUNT(*) FROM t_booking WHERE booking_no LIKE 'BE%'")[0][0]) > 0:
        print('检测到第二批数据已注入过（BE 开头的订厢单），本次跳过。')
        return

    MGR[0] = login('manager')['token']

    c = {k: max_id(t) for k, t in [
        ('booking', 't_booking'), ('session', 't_usage_session'), ('bill', 't_bill'),
        ('seg', 't_billing_segment'), ('slot', 't_booking_slot'), ('event', 't_session_event'),
        ('txn', 't_wallet_transaction'), ('coupon', 't_coupon')]}
    seq = [0]

    def next_no(prefix):
        seq[0] += 1
        return prefix + '%05d' % seq[0]

    bookings, sessions, bills, segs, slots, events, txns, coupons = [], [], [], [], [], [], [], []
    wallet_cons, used_coupon_members, manual_used = [], set(), set()

    USED_COUPONS = {
        12: {'name': '满200减30', 'type': 1, 'face': D(30), 'min': D(200)},
        18: {'name': '满200减20', 'type': 1, 'face': D(20), 'min': D(200)},
        25: {'name': '会员九折券', 'type': 2, 'face': D('0.90'), 'min': D(100)},
    }
    MANUAL_DISCOUNTS = {16: (D(10), '会员生日当月到店礼遇'), 24: (D(20), '包厢设备检修补偿')}

    def add_history(room, member, s, e, extend=None):
        qt = quote(room, member, s, e, False)
        qp = quote(room, member, s, e, True)
        use_pkg = D(qp['payableAmount']) < D(qt['payableAmount'])
        prepay = D((qp if use_pkg else qt)['payableAmount'])
        if extend is None:
            extend = rng.choice([0, 0, 0, 2, 5])
        checkout = e + timedelta(minutes=extend)
        fq = quote(room, member, s, checkout, use_pkg)
        orig = D(fq['originalAmount'])
        mdisc = D(fq.get('memberDiscount'))
        after_m = D(fq['payableAmount'])

        coupon_disc, manual_disc, adj_reason, coupon_applied = D0, D0, None, False
        cu = USED_COUPONS.get(member)
        if cu and member not in used_coupon_members and orig >= cu['min']:
            cd = min(cu['face'], after_m) if cu['type'] == 1 else D(after_m * (D(1) - cu['face']))
            if cd > 0:
                coupon_disc = D(cd)
                used_coupon_members.add(member)
                coupon_applied = True
        md = MANUAL_DISCOUNTS.get(member)
        if md and member not in manual_used and orig >= D(120):
            manual_disc = D(min(md[0], max(D0, after_m - coupon_disc)))
            if manual_disc > 0:
                adj_reason = md[1]
                manual_used.add(member)
        payable = D(max(D0, after_m - coupon_disc - manual_disc))

        c['booking'] += 1
        bid = c['booking']
        c['session'] += 1
        sid = c['session']
        c['bill'] += 1
        billid = c['bill']

        created = s - timedelta(minutes=rng.randint(25, 150))
        settled = checkout + timedelta(minutes=rng.randint(2, 4))
        bk_no = next_no('BE')
        se_no = next_no('SE')
        bill_no = 'BILLE' + bk_no[2:]

        due = D(payable - prepay)
        pay_method = 1
        if member in WALLET_MEMBERS and due > 0 and rng.random() < 0.5:
            pay_method = 2
            wallet_cons.append((checkout + timedelta(seconds=3), member, due, billid, bid))

        bookings.append(([str(bid), S(bk_no), str(member), str(room), DT(s), DT(e),
                          '1' if use_pkg else '0', '3', NUM(prepay), NUM(prepay), '1', NUM(0),
                          S(str(rng.randint(100000, 999999))), NUM(0), 'NULL', DT(created), DT(checkout)]))
        sessions.append([str(sid), S(se_no), str(bid), str(room), str(member), DT(s), DT(s),
                         DT(e), DT(checkout), '4', '0', NUM(0), DT(created), DT(checkout)])
        bills.append([str(billid), S(bill_no), str(sid), str(bid), str(member), NUM(orig), NUM(mdisc),
                      NUM(coupon_disc), NUM(manual_disc), NUM(payable), NUM(payable), str(pay_method),
                      '1', DT(settled), DT(settled), S(adj_reason), '1' if adj_reason else 'NULL'])
        for i, sg in enumerate(fq.get('segments') or []):
            c['seg'] += 1
            segs.append([str(c['seg']), str(billid), str(sid), str(int(sg['segmentType'])),
                         S(sg.get('segmentStart')), S(sg.get('segmentEnd')),
                         INT(sg.get('periodType')),
                         NUM(sg.get('unitPrice')) if sg.get('unitPrice') is not None else 'NULL',
                         str(int(sg.get('durationMinutes') or 0)), NUM(sg.get('amount')),
                         str(int(sg.get('sortNo') or (i + 1))), DT(settled)])
        t = s
        while t < e:
            c['slot'] += 1
            slots.append([str(c['slot']), str(bid), str(room), DT(t), '30', DT(created)])
            t += timedelta(minutes=30)
        c['event'] += 1
        events.append([str(c['event']), str(sid), S('CHECKIN'), DT(s), 'NULL', str(room), '2',
                       S('核销开台，计时开始'), DT(s)])
        c['event'] += 1
        events.append([str(c['event']), str(sid), S('CHECKOUT'), DT(checkout), str(room), str(room), '2',
                       S('退厢结算，应付 %s 元（预付 %s 元）' % (format(payable, 'f'), format(prepay, 'f'))), DT(settled)])
        if coupon_applied:
            c['coupon'] += 1
            coupons.append([str(c['coupon']), S(next_no('CPE')), str(member), S(cu['name']),
                            str(cu['type']), NUM(cu['face']), NUM(cu['min']), '1',
                            DT(settled - timedelta(days=15)), DT(settled + timedelta(days=10)),
                            str(billid), DT(settled), DT(settled - timedelta(days=15))])

    occupied = {}

    def pick_slot(d, room):
        for _ in range(120):
            start_min = rng.choice([9 * 60, 9 * 60 + 30, 10 * 60, 10 * 60 + 30, 13 * 60, 13 * 60 + 30,
                                    14 * 60, 14 * 60 + 30, 15 * 60, 15 * 60 + 30, 16 * 60, 16 * 60 + 30,
                                    17 * 60, 18 * 60, 18 * 60 + 30, 19 * 60, 19 * 60 + 30, 20 * 60, 20 * 60 + 30])
            dur = rng.choices([90, 120, 150, 180, 210, 240], weights=[1, 3, 4, 5, 3, 3])[0]
            if start_min + dur > 23 * 60:
                continue
            s = datetime(d.year, d.month, d.day) + timedelta(minutes=start_min)
            e = s + timedelta(minutes=dur)
            ok = True
            for (a, b) in occupied.get((room, d), []):
                if s < b and a < e:
                    ok = False
                    break
            if ok:
                occupied.setdefault((room, d), []).append((s, e))
                return s, e
        return None

    deck = []

    def next_member():
        if not deck:
            deck.extend(NEW_MEMBERS)
            rng.shuffle(deck)
        return deck.pop()

    d = date(2026, 12, 8)
    while d <= date(2026, 12, 29):
        weekend = d.weekday() >= 5
        for room in ROOMS:
            n = rng.choices([0, 1, 2], weights=[15, 50, 35] if weekend else [30, 55, 15])[0]
            for _ in range(n):
                picked = pick_slot(d, room)
                if not picked:
                    continue
                s, e = picked
                add_history(room, next_member(), s, e)
        d += timedelta(days=1)

    # 今日（12-30）上午新包厢已完成的两单
    add_history(6, 18, datetime(2026, 12, 30, 8, 0), datetime(2026, 12, 30, 9, 0), extend=0)
    add_history(9, 22, datetime(2026, 12, 30, 8, 0), datetime(2026, 12, 30, 9, 30), extend=0)

    # ---------- 储值模拟 ----------
    base = {
        12: (1000, datetime(2026, 12, 1, 10, 10)), 13: (500, datetime(2026, 12, 1, 15, 20)),
        14: (2000, datetime(2026, 12, 2, 9, 30)), 15: (500, datetime(2026, 12, 2, 14, 0)),
        16: (1000, datetime(2026, 12, 3, 11, 15)), 17: (500, datetime(2026, 12, 3, 19, 0)),
        18: (1000, datetime(2026, 12, 4, 10, 5)), 20: (2000, datetime(2026, 12, 4, 16, 40)),
        21: (500, datetime(2026, 12, 5, 9, 20)), 22: (1000, datetime(2026, 12, 5, 18, 10)),
        24: (1000, datetime(2026, 12, 6, 13, 30)), 25: (500, datetime(2026, 12, 6, 20, 0)),
        26: (2000, datetime(2026, 12, 7, 10, 30)), 28: (500, datetime(2026, 12, 7, 15, 50)),
        30: (2000, datetime(2026, 12, 7, 19, 30)),
    }
    extra = [(14, 1000, datetime(2026, 12, 18, 18, 0)), (20, 500, datetime(2026, 12, 21, 12, 30)),
             (26, 1000, datetime(2026, 12, 19, 17, 10)), (30, 1000, datetime(2026, 12, 20, 11, 40))]
    evs = [('R', t, m, a) for (m, (a, t)) in base.items()] + [('R', t, m, a) for (m, a, t) in extra]
    evs += [('C', t, m, due, billid, bid) for (t, m, due, billid, bid) in wallet_cons]
    evs.sort(key=lambda x: (x[1], 0 if x[0] == 'R' else 1))

    state = {m: {'p': D0, 'g': D0, 'ge': None} for m in WALLET_MEMBERS}

    def recharge_txn(m, amount, t):
        st = state[m]
        bonus = GIFT.get(int(amount), D0)
        st['p'] = D(st['p'] + D(amount))
        st['g'] = D(st['g'] + bonus)
        st['ge'] = t + timedelta(days=365)
        c['txn'] += 1
        txns.append([str(c['txn']), S(next_no('WE')), str(m), '1', NUM(amount), NUM(bonus),
                     NUM(st['p']), NUM(st['g']), 'NULL', 'NULL', 'NULL',
                     S('储值充值，赠送 ' + format(bonus, 'f')), DT(t)])

    for ev in evs:
        if ev[0] == 'R':
            _, t, m, amount = ev
            recharge_txn(m, amount, t)
        else:
            _, t, m, due, billid, bid = ev
            st = state[m]
            guard = 0
            while True:
                avail_gift = st['g'] if (st['g'] > 0 and (st['ge'] is None or st['ge'] >= t)) else D0
                if D(avail_gift + st['p']) >= due or guard > 5:
                    break
                guard += 1
                shortfall = D(due - avail_gift - st['p'])
                pick = 2000
                for a in (200, 500, 1000, 2000):
                    if D(a) + GIFT[a] >= shortfall:
                        pick = a
                        break
                recharge_txn(m, pick, t - timedelta(seconds=5))
                st = state[m]
            avail_gift = st['g'] if (st['g'] > 0 and (st['ge'] is None or st['ge'] >= t)) else D0
            gift_use = min(avail_gift, due)
            principal_use = D(due - gift_use)
            st['g'] = D(st['g'] - gift_use)
            st['p'] = D(st['p'] - principal_use)
            c['txn'] += 1
            txns.append([str(c['txn']), S(next_no('WE')), str(m), '3', NUM(principal_use), NUM(gift_use),
                         NUM(st['p']), NUM(st['g']), str(billid), str(bid), 'NULL', S('包厢消费补差'), DT(t)])

    # 已过期优惠券
    for (m, name, typ, face, min_amt, vf, vt) in [
        (14, '满200减20', 1, 20, 200, '2026-11-01 00:00:00', '2026-11-30 23:59:59'),
        (26, '会员8.8折券', 2, '0.88', 150, '2026-11-15 00:00:00', '2026-12-15 23:59:59'),
    ]:
        c['coupon'] += 1
        coupons.append([str(c['coupon']), S(next_no('CPE')), str(m), S(name), str(typ), NUM(face), NUM(min_amt), '2',
                        DT(vf), DT(vt), 'NULL', 'NULL', DT(vf)])
        # coupons 追加顺序在已用券之后，可能打乱 id 递增；用独立 id 预留，见下方重编号处理

    # 修正：已用券与过期券均按 c['coupon'] 递增，直接按当前顺序没问题（过期券后插入时 id 已继续递增）

    # ---------- SQL ----------
    def ins(table, cols, rows):
        out = []
        for i in range(0, len(rows), 80):
            chunk = rows[i:i + 80]
            out.append('INSERT INTO %s (%s) VALUES\n' % (table, ','.join(cols)) +
                       ',\n'.join('(' + ','.join(r) + ')' for r in chunk) + ';')
        return '\n'.join(out)

    sql = ['SET NAMES utf8mb4;', 'START TRANSACTION;']
    sql.append(ins('t_booking', ['id', 'booking_no', 'member_id', 'room_id', 'start_time', 'end_time',
                                 'use_package', 'status', 'total_amount', 'paid_amount', 'pay_method',
                                 'deposit_amount', 'entry_code', 'refund_amount', 'cancel_reason',
                                 'created_at', 'updated_at'], bookings))
    sql.append(ins('t_usage_session', ['id', 'session_no', 'booking_id', 'room_id', 'member_id',
                                       'checkin_time', 'billing_start_time', 'expected_release_time', 'checkout_time',
                                       'status', 'transfer_minutes', 'transfer_amount', 'created_at', 'updated_at'], sessions))
    sql.append(ins('t_bill', ['id', 'bill_no', 'session_id', 'booking_id', 'member_id', 'original_amount',
                              'member_discount', 'coupon_discount', 'manual_discount', 'payable_amount',
                              'paid_amount', 'pay_method', 'pay_status', 'settled_at', 'created_at',
                              'adjust_reason', 'adjust_by'], bills))
    sql.append(ins('t_billing_segment', ['id', 'bill_id', 'session_id', 'segment_type', 'segment_start',
                                         'segment_end', 'period_type', 'unit_price', 'duration_minutes',
                                         'amount', 'sort_no', 'created_at'], segs))
    sql.append(ins('t_booking_slot', ['id', 'booking_id', 'room_id', 'slot_start', 'slot_minutes', 'created_at'], slots))
    sql.append(ins('t_session_event', ['id', 'session_id', 'event_type', 'event_time', 'from_room_id',
                                       'to_room_id', 'operator_id', 'remark', 'created_at'], events))
    sql.append(ins('t_wallet_transaction', ['id', 'txn_no', 'member_id', 'txn_type', 'amount', 'gift_amount',
                                            'principal_after', 'gift_after', 'bill_id', 'booking_id',
                                            'operator_id', 'remark', 'created_at'], txns))
    sql.append(ins('t_coupon', ['id', 'coupon_code', 'member_id', 'coupon_name', 'discount_type', 'face_value',
                                'min_amount', 'status', 'valid_from', 'valid_to', 'used_bill_id', 'used_at',
                                'created_at'], coupons))

    for m in NEW_MEMBERS:
        created = '2026-11-%02d 10:00:00' % (m - 10)
        if m in state:
            st = state[m]
            sql.append("UPDATE t_member SET principal_balance=%s, gift_balance=%s, gift_expire_at=%s, "
                       "created_at=%s, updated_at=%s WHERE id=%d;" % (
                           NUM(st['p']), NUM(st['g']), DT(st['ge']) if st['ge'] else 'NULL',
                           S(created), S(created), m))
        else:
            sql.append("UPDATE t_member SET created_at=%s, updated_at=%s WHERE id=%d;" % (
                S(created), S(created), m))
    sql.append('COMMIT;')
    sql_exec('\n'.join(sql))
    print('第二批历史数据已写入：订厢 %d 单，计时 %d 条，账单 %d 张，分段 %d 段，时段 %d 条，流水 %d 条，优惠券 %d 张' % (
        len(bookings), len(sessions), len(bills), len(segs), len(slots), len(txns), len(coupons)))

    # ---------- 接口补充 ----------
    def create_and_pay(member, room, s, e, pay='ONLINE'):
        qt = quote(room, member, s, e, False)
        qp = quote(room, member, s, e, True)
        use_pkg = D(qp['payableAmount']) < D(qt['payableAmount'])
        b = api('POST', '/bookings', MGR[0], {'memberId': member, 'roomId': room,
                                              'startTime': s.strftime('%Y-%m-%d %H:%M:%S'),
                                              'endTime': e.strftime('%Y-%m-%d %H:%M:%S'),
                                              'usePackage': use_pkg})
        api('POST', '/bookings/%s/pay' % b['id'], MGR[0], {'payMethod': pay})
        return b

    future = [
        (11, 6, datetime(2026, 12, 30, 15, 0), datetime(2026, 12, 30, 17, 0)),
        (12, 7, datetime(2026, 12, 30, 18, 30), datetime(2026, 12, 30, 21, 30)),
        (13, 8, datetime(2026, 12, 31, 14, 0), datetime(2026, 12, 31, 16, 30)),
        (14, 9, datetime(2026, 12, 31, 19, 0), datetime(2026, 12, 31, 22, 0)),
        (15, 10, datetime(2027, 1, 1, 15, 0), datetime(2027, 1, 1, 18, 0)),
        (16, 6, datetime(2027, 1, 2, 14, 0), datetime(2027, 1, 2, 17, 0)),
        (18, 9, datetime(2027, 1, 2, 19, 0), datetime(2027, 1, 2, 21, 30)),
        (20, 10, datetime(2027, 1, 3, 14, 0), datetime(2027, 1, 3, 17, 0)),
    ]
    for (m, r, s, e) in future:
        create_and_pay(m, r, s, e)
    print('新包厢未来预订新增 %d 单' % len(future))

    act_b = create_and_pay(17, 8, datetime(2026, 12, 30, 9, 30), datetime(2026, 12, 30, 12, 0))
    act_s = api('POST', '/sessions/checkin', MGR[0], {'bookingId': act_b['id']})
    print('新包厢正在计时：听泉 会话 %s' % act_s.get('sessionNo'))

    # ---------- 存茶 ----------
    def add_can(member, name, cat, grams, sday, shelf, remark):
        return api('POST', '/tea', MGR[0], {'memberId': member, 'teaName': name, 'category': cat,
                                            'totalGrams': grams, 'storageDate': sday, 'shelfLifeDays': shelf,
                                            'remark': remark})

    def tea_rows(storage_id, member, rows, remaining):
        stmts = []
        for (grams, at, remark) in rows:
            stmts.append("INSERT INTO t_tea_usage (storage_id, member_id, grams, used_at, operator_id, remark, created_at) "
                         "VALUES (%d, %d, %s, %s, 2, %s, %s);" % (
                             storage_id, member, NUM(grams), S(at), S(remark), S(at)))
        if remaining is not None:
            stmts.append("UPDATE t_tea_storage SET remaining_grams=%s WHERE id=%d;" % (NUM(remaining), storage_id))
        sql_exec('\n'.join(stmts))

    can = {}
    can['c11'] = add_can(11, '黄山毛峰', '绿茶', 100, '2026-12-01', 270, '')
    can['c12'] = add_can(14, '祁门红茶', '红茶', 150, '2026-11-05', 365, '礼盒拆封寄存')
    can['c13'] = add_can(17, '六安瓜片', '绿茶', 80, '2026-07-20', 180, '临期请尽快取用')
    can['c14'] = add_can(22, '冻顶乌龙', '乌龙茶', 200, '2026-12-08', 365, '台湾高山茶')
    can['c15'] = add_can(26, '陈皮普洱', '黑茶', 300, '2026-10-01', 540, '')
    can['c16'] = add_can(30, '蒙顶甘露', '绿茶', 60, '2026-12-15', 270, '')
    tea_rows(can['c11']['id'], 11, [(30, '2026-12-12 14:00:00', '包厢品饮取用')], 70)
    tea_rows(can['c12']['id'], 14, [(40, '2026-11-26 15:00:00', '包厢品饮取用')], 110)
    tea_rows(can['c13']['id'], 17, [(25, '2026-11-30 16:00:00', '包厢品饮取用')], 55)
    api('POST', '/tea/%s/loss' % can['c15']['id'], MGR[0], {'grams': 40, 'remark': '受潮霉变报损'})
    api('POST', '/tea/%s/inventory' % can['c16']['id'], MGR[0], {'actualGrams': 57, 'remark': '盘点差异调整，盘亏 3 克'})
    print('新会员存茶新增 %d 罐（含报损 1、盘点 1）' % len(can))

    # ---------- 优惠券（未使用） ----------
    new_coupons = [
        (11, '满200减30', 1, 30, 200, 30), (13, '新客满100减15', 1, 15, 100, 30),
        (15, '会员9折券', 2, '0.90', 100, 20), (17, '满300减40', 1, 40, 300, 30),
        (19, '满200减20', 1, 20, 200, 30), (21, '满500减80', 1, 80, 500, 45),
        (23, '会员8.8折券', 2, '0.88', 150, 15), (27, '满200减30', 1, 30, 200, 30),
        (29, '满400减50', 1, 50, 400, 30), (30, '满300减50', 1, 50, 300, 30),
    ]
    for (m, name, typ, face, min_amt, days) in new_coupons:
        api('POST', '/coupons', MGR[0], {'memberId': m, 'couponName': name, 'discountType': typ,
                                         'faceValue': float(face), 'minAmount': min_amt, 'validDays': days})
    print('新会员优惠券新发放 %d 张' % len(new_coupons))

    # ---------- 客服会话 ----------
    KEFU = login('kefu')['token']
    tokens = {}

    def mtoken(mid):
        if mid not in tokens:
            tokens[mid] = login(phone(mid))['token']
        return tokens[mid]

    def say(conv_id, token, content):
        return api('POST', '/chat/conversations/%s/messages' % conv_id, token, {'content': content})

    script = {
        11: [(11, '你好，请问元旦当天按周末价还是工作日价？')],
        15: [(15, '我想订周六晚上的大包间，可以提前多久到？'),
             (-1, '您好，建议提前 10 分钟到店，前台报入场码核销即可。')],
        20: [(20, '存茶罐号在哪里查看？'),
             (-1, '您好，可在“我的存茶”中查看罐号与剩余克数。'),
             (20, '好的，谢谢')],
    }
    for mid, msgs in script.items():
        conv = api('POST', '/chat/service', mtoken(mid), {})
        for (who, content) in msgs:
            say(conv['id'], KEFU if who == -1 else mtoken(mid), content)
        print('  会话 #%s 会员 %s 已初始化' % (conv['id'], members[mid]))

    # ---------- 汇总 ----------
    counts = sql_query("SELECT (SELECT COUNT(*) FROM t_booking), (SELECT COUNT(*) FROM t_bill), "
                       "(SELECT COUNT(*) FROM t_usage_session), (SELECT COUNT(*) FROM t_member), "
                       "(SELECT COUNT(*) FROM t_room), (SELECT COUNT(*) FROM t_tea_storage), "
                       "(SELECT COUNT(*) FROM t_coupon), (SELECT COUNT(*) FROM t_chat_conversation)")[0]
    print('第二批注入完成：订厢 %s / 账单 %s / 计时 %s / 会员 %s / 包厢 %s / 存茶 %s / 优惠券 %s / 会话 %s' % tuple(counts))
    try:
        st = api('GET', '/stats/overview?from=2026-12-24&to=2026-12-30', MGR[0])
        print('近 7 天统计：营收 %s 元，结算 %s 单，客单价 %s 元，复购率 %s%%，会员 %s 位；包厢利用率 %s' % (
            st['totalRevenue'], st['orderCount'], st['avgTicket'], st['repurchaseRate'], st['memberCount'],
            ', '.join('%s %.1f%%' % (x['roomName'], x['rate']) for x in st['roomUtilization'])))
    except Exception as e:
        print('统计接口读取失败（可忽略）：', e)


if __name__ == '__main__':
    main()
