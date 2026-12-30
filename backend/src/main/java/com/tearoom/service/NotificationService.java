package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Booking;
import com.tearoom.entity.Member;
import com.tearoom.entity.Notification;
import com.tearoom.entity.Room;
import com.tearoom.entity.TeaStorage;
import com.tearoom.mapper.BookingMapper;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.NotificationMapper;
import com.tearoom.mapper.RoomMapper;
import com.tearoom.mapper.TeaStorageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationMapper notificationMapper;
    private final BookingMapper bookingMapper;
    private final RoomMapper roomMapper;
    private final MemberMapper memberMapper;
    private final TeaStorageMapper teaStorageMapper;

    private static final DateTimeFormatter FMT_RANGE = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyMember(Long memberId, String type, String title, String content, String refKey, String bizType, Long bizId) {
        if (memberId == null) return;
        insert("MEMBER", memberId, type, refKey, title, content, bizType, bizId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyStaff(String type, String title, String content, String refKey, String bizType, Long bizId) {
        insert("STAFF", 0L, type, refKey, title, content, bizType, bizId);
    }

    /** 带去重键的通知，返回是否实际新增（定时任务使用，避免同一事件重复提醒）。 */
    public boolean notifyOnce(String receiverType, Long receiverId, String type, String title, String content,
                              String refKey, String bizType, Long bizId) {
        Long exists = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, type).eq(Notification::getRefKey, refKey));
        if (exists != null && exists > 0) return false;
        try {
            insert(receiverType, receiverId, type, refKey, title, content, bizType, bizId);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    private void insert(String receiverType, Long receiverId, String type, String refKey, String title,
                        String content, String bizType, Long bizId) {
        Notification n = new Notification();
        n.setReceiverType(receiverType);
        n.setReceiverId(receiverId);
        n.setType(type);
        n.setRefKey(refKey);
        n.setBizType(bizType);
        n.setBizId(bizId);
        n.setTitle(title);
        n.setContent(content == null ? "" : content.length() > 480 ? content.substring(0, 480) : content);
        n.setReadFlag(0);
        n.setCreatedAt(LocalDateTime.now());
        notificationMapper.insert(n);
    }

    /** 客服角色（CUSTOMER_SERVICE）：消息中心只展示与顾客/同事的会话，不展示系统运营通知 */
    private boolean isServiceRole(LoginUser user) {
        return !user.isCustomer() && "CUSTOMER_SERVICE".equals(user.role());
    }

    private void applyReceiver(LambdaQueryWrapper<Notification> w, LoginUser user) {
        if (user.isCustomer()) {
            if (user.memberId() == null) throw new BizException("当前账号不是会员");
            w.eq(Notification::getReceiverType, "MEMBER").eq(Notification::getReceiverId, user.memberId());
        } else {
            w.eq(Notification::getReceiverType, "STAFF")
                    .and(x -> x.eq(Notification::getReceiverId, 0L).or().eq(Notification::getReceiverId, user.id()));
        }
    }

    public List<Notification> list(LoginUser user) {
        if (isServiceRole(user)) return new ArrayList<>();
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        w.orderByDesc(Notification::getId).last("limit 100");
        return notificationMapper.selectList(w);
    }

    public long unreadCount(LoginUser user) {
        if (isServiceRole(user)) return 0;
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        w.eq(Notification::getReadFlag, 0);
        Long c = notificationMapper.selectCount(w);
        return c == null ? 0 : c;
    }

    public void markRead(Long id, LoginUser user) {
        if (isServiceRole(user)) throw new BizException(403, "客服仅处理与顾客或同事的会话");
        Notification n = notificationMapper.selectById(id);
        if (n == null) throw new BizException("消息不存在");
        boolean mine = user.isCustomer()
                ? ("MEMBER".equals(n.getReceiverType()) && java.util.Objects.equals(n.getReceiverId(), user.memberId()))
                : "STAFF".equals(n.getReceiverType());
        if (!mine) throw new BizException(403, "无权操作他人消息");
        if (n.getReadFlag() == null || n.getReadFlag() == 0) {
            n.setReadFlag(1);
            notificationMapper.updateById(n);
        }
    }

    public void markAllRead(LoginUser user) {
        if (isServiceRole(user)) return;
        LambdaUpdateWrapper<Notification> w = new LambdaUpdateWrapper<>();
        if (user.isCustomer()) {
            w.eq(Notification::getReceiverType, "MEMBER").eq(Notification::getReceiverId, user.memberId());
        } else {
            w.eq(Notification::getReceiverType, "STAFF").eq(Notification::getReceiverId, 0L);
        }
        w.eq(Notification::getReadFlag, 0).set(Notification::getReadFlag, 1);
        notificationMapper.update(null, w);
    }

    // ==================== 会话（消息对话） ====================

    private String convKey(Notification n) {
        if (n.getBizType() != null && n.getBizId() != null) return n.getBizType() + ":" + n.getBizId();
        return "MSG:" + n.getId();
    }

    private String categoryOf(String bizType) {
        if ("BOOKING".equals(bizType)) return "booking";
        if ("TEA".equals(bizType)) return "tea";
        if ("WALLET".equals(bizType)) return "wallet";
        return "system";
    }

    private static String plain(BigDecimal v) {
        if (v == null) return "0";
        return v.stripTrailingZeros().toPlainString();
    }

    /** 计算会话的标题与副标题（按业务对象反查） */
    private String[] resolveHead(String bizType, Long bizId, Notification fallback, LoginUser user) {
        try {
            if ("BOOKING".equals(bizType)) {
                Booking b = bookingMapper.selectById(bizId);
                if (b != null) {
                    Room r = roomMapper.selectById(b.getRoomId());
                    String room = r == null ? "包厢" : r.getRoomName();
                    String time = b.getStartTime().format(FMT_RANGE) + " ~ " + b.getEndTime().format(FMT_RANGE);
                    if (user.isCustomer()) return new String[]{room + " · 订厢", time};
                    Member m = memberMapper.selectById(b.getMemberId());
                    return new String[]{room + " · " + (m == null ? "顾客" : m.getNickname()), time};
                }
            } else if ("TEA".equals(bizType)) {
                TeaStorage t = teaStorageMapper.selectById(bizId);
                if (t != null) {
                    return new String[]{t.getTeaName() + " · 罐号 " + t.getCanNo(),
                            "剩余 " + plain(t.getRemainingGrams()) + " 克 · 到期 " + t.getExpireDate()};
                }
            } else if ("WALLET".equals(bizType)) {
                return new String[]{"账户与余额提醒", "充值、赠送与余额变动通知"};
            }
        } catch (Exception ignored) {
        }
        return new String[]{fallback.getTitle(), ""};
    }

    /** 会话列表：按业务对象聚合消息，返回每个会话的最后一条与未读数 */
    public List<Map<String, Object>> conversations(LoginUser user) {
        if (isServiceRole(user)) return new ArrayList<>();
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        w.orderByDesc(Notification::getId).last("limit 300");
        List<Notification> all = notificationMapper.selectList(w);

        Map<String, List<Notification>> groups = new LinkedHashMap<>();
        for (Notification n : all) {
            groups.computeIfAbsent(convKey(n), k -> new ArrayList<>()).add(n);
        }
        List<Map<String, Object>> res = new ArrayList<>();
        for (Map.Entry<String, List<Notification>> e : groups.entrySet()) {
            List<Notification> msgs = e.getValue();
            Notification last = msgs.get(0); // 倒序后第一条即该会话最新一条
            boolean legacy = last.getBizType() == null || last.getBizId() == null;
            String bizType = legacy ? "MSG" : last.getBizType();
            Long bizId = legacy ? last.getId() : last.getBizId();
            String[] head = resolveHead(bizType, bizId, last, user);
            long unread = msgs.stream().filter(m -> m.getReadFlag() != null && m.getReadFlag() == 0).count();
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("key", e.getKey());
            c.put("bizType", bizType);
            c.put("bizId", bizId);
            c.put("category", categoryOf(bizType));
            c.put("title", head[0]);
            c.put("subtitle", head[1]);
            c.put("lastTitle", last.getTitle());
            c.put("lastContent", last.getContent());
            c.put("lastTime", last.getCreatedAt());
            c.put("unreadCount", unread);
            c.put("total", legacy ? 1 : msgs.size());
            res.add(c);
        }
        return res;
    }

    /** 会话详情：按业务对象取全部消息，顺带把未读标为已读 */
    public Map<String, Object> conversation(LoginUser user, String bizType, Long bizId) {
        if (isServiceRole(user)) throw new BizException(403, "客服仅处理与顾客或同事的会话");
        if (bizType == null || bizType.isBlank() || bizId == null) throw new BizException("消息参数不完整");
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        if ("MSG".equals(bizType)) {
            w.eq(Notification::getId, bizId);
        } else {
            w.eq(Notification::getBizType, bizType).eq(Notification::getBizId, bizId);
        }
        w.orderByAsc(Notification::getId);
        List<Notification> msgs = notificationMapper.selectList(w);
        if (msgs.isEmpty()) throw new BizException("消息不存在或无权查看");
        for (Notification n : msgs) {
            if (n.getReadFlag() != null && n.getReadFlag() == 0) {
                n.setReadFlag(1);
                notificationMapper.updateById(n);
            }
        }
        Notification newest = msgs.get(msgs.size() - 1);
        String[] head = resolveHead(bizType, bizId, newest, user);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("key", "MSG".equals(bizType) ? "MSG:" + bizId : bizType + ":" + bizId);
        res.put("bizType", bizType);
        res.put("bizId", bizId);
        res.put("category", categoryOf(bizType));
        res.put("title", head[0]);
        res.put("subtitle", head[1]);
        res.put("messages", msgs);
        return res;
    }
}
