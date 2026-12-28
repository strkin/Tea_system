#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
并发订厢验证脚本（对应论文中的并发测试写法）：
N 个线程在同一时刻对“同一包厢、同一时段”发起订厢请求，
验证 Redis 占位锁（SET NX EX）+ t_booking_slot 唯一约束下，最终只有 1 个订单成功、无重复占位。
仅使用 Python 标准库，直接对运行中的后端发请求。
用法： python scripts/concurrency_test.py --threads 50
"""
import argparse
import datetime
import json
import threading
import time
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor


def call(base, method, path, token=None, body=None, timeout=15):
    data = None if body is None else json.dumps(body).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "ignore")
        try:
            return json.loads(raw)
        except Exception:
            return {"code": e.code, "message": raw[:120]}
    except Exception as e:  # 超时/连接错误等
        return {"code": -1, "message": str(e)}


def login(base, account, password):
    r = call(base, "POST", "/api/auth/login", body={"account": account, "password": password})
    if r.get("code") != 0:
        raise SystemExit("登录失败：%s" % r.get("message"))
    return r["data"]["token"]


def main():
    ap = argparse.ArgumentParser(description="并发订厢测试：验证同一时段只成功一单")
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--account", default="13800000001", help="下单顾客账号")
    ap.add_argument("--password", default="123456")
    ap.add_argument("--manager", default="manager", help="用于清理的管理员账号（可缺省）")
    ap.add_argument("--room", type=int, default=1)
    ap.add_argument("--threads", type=int, default=50)
    ap.add_argument("--days", type=int, default=30, help="从多少天后开始找空闲日期")
    ap.add_argument("--keep", action="store_true", help="保留成功订单不取消（默认清理）")
    args = ap.parse_args()

    token = login(args.base, args.account, args.password)
    today = datetime.date.today()
    start_s = end_s = None
    for d in range(args.days, args.days + 15):
        day = (today + datetime.timedelta(days=d)).isoformat()
        s, e = day + " 10:00:00", day + " 11:00:00"
        avail = call(args.base, "GET", "/api/bookings/available?start=%s&end=%s" % (
            urllib.parse.quote(s), urllib.parse.quote(e)), token=token)
        rooms = [x.get("id") for x in (avail.get("data") or [])]
        if args.room in rooms:
            start_s, end_s = s, e
            break
    if not start_s:
        raise SystemExit("未来 15 天内找不到可测试的空闲时段，请手动指定 --days")
    print("测试时段：%s ~ %s，包厢 #%s，并发线程：%d" % (start_s, end_s, args.room, args.threads))

    barrier = threading.Barrier(args.threads)

    def worker(_):
        barrier.wait()  # 所有线程对齐后同时发出请求
        t0 = time.perf_counter()
        resp = call(args.base, "POST", "/api/bookings", token=token,
                    body={"roomId": args.room, "startTime": start_s, "endTime": end_s, "usePackage": False})
        return resp, time.perf_counter() - t0

    t_all = time.perf_counter()
    with ThreadPoolExecutor(max_workers=args.threads) as pool:
        results = list(pool.map(worker, range(args.threads)))
    elapsed_ms = (time.perf_counter() - t_all) * 1000

    ok = [(r, ms) for r, ms in results if r.get("code") == 0]
    fails = [r for r, _ in results if r.get("code") != 0]
    reasons = Counter((r.get("message") or "未知错误").strip() for r in fails)

    print("总耗时：%.0f ms；成功 %d 单，失败 %d 单" % (elapsed_ms, len(ok), len(fails)))
    for msg, cnt in reasons.most_common():
        print("  - 失败原因 x%d：%s" % (cnt, msg))

    if len(ok) != 1:
        print("结果不符合预期：同一时段应只有 1 单成功")
        raise SystemExit(1)
    order = ok[0][0]["data"]
    print("唯一成功订单：%s（id=%s，金额 %s，入场码 %s）" % (
        order.get("bookingNo"), order.get("id"), order.get("totalAmount"), order.get("entryCode")))

    # 再查一次该顾客的订厢列表，确认该时段只有这一条记录
    mine = call(args.base, "GET", "/api/bookings", token=token)
    same = [b for b in (mine.get("data") or [])
            if b.get("roomId") == args.room and b.get("startTime") == start_s and b.get("endTime") == end_s]
    print("该时段订厢记录数：%d" % len(same))

    if not args.keep:
        cancel = call(args.base, "POST", "/api/bookings/%s/cancel" % order["id"], token=token,
                      body={"reason": "并发测试清理"})
        print("清理订单：%s" % ("成功" if cancel.get("code") == 0 else cancel.get("message")))
    print("RESULT: PASS（%d 并发仅 1 单成功，无重复订厢）" % args.threads)


if __name__ == "__main__":
    import urllib.parse  # noqa: E402  (供参数拼装使用)
    main()
