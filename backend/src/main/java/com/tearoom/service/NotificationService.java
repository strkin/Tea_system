package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Notification;
import com.tearoom.mapper.NotificationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationMapper notificationMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyMember(Long memberId, String type, String title, String content, String refKey) {
        if (memberId == null) return;
        insert("MEMBER", memberId, type, refKey, title, content);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyStaff(String type, String title, String content, String refKey) {
        insert("STAFF", 0L, type, refKey, title, content);
    }

    /** 带去重键的通知，返回是否实际新增（定时任务使用，避免同一事件重复提醒）。 */
    public boolean notifyOnce(String receiverType, Long receiverId, String type, String title, String content, String refKey) {
        Long exists = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, type).eq(Notification::getRefKey, refKey));
        if (exists != null && exists > 0) return false;
        try {
            insert(receiverType, receiverId, type, refKey, title, content);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    private void insert(String receiverType, Long receiverId, String type, String refKey, String title, String content) {
        Notification n = new Notification();
        n.setReceiverType(receiverType);
        n.setReceiverId(receiverId);
        n.setType(type);
        n.setRefKey(refKey);
        n.setTitle(title);
        n.setContent(content == null ? "" : content.length() > 480 ? content.substring(0, 480) : content);
        n.setReadFlag(0);
        n.setCreatedAt(LocalDateTime.now());
        notificationMapper.insert(n);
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
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        w.orderByDesc(Notification::getId).last("limit 100");
        return notificationMapper.selectList(w);
    }

    public long unreadCount(LoginUser user) {
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        applyReceiver(w, user);
        w.eq(Notification::getReadFlag, 0);
        Long c = notificationMapper.selectCount(w);
        return c == null ? 0 : c;
    }

    public void markRead(Long id, LoginUser user) {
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
        LambdaUpdateWrapper<Notification> w = new LambdaUpdateWrapper<>();
        if (user.isCustomer()) {
            w.eq(Notification::getReceiverType, "MEMBER").eq(Notification::getReceiverId, user.memberId());
        } else {
            w.eq(Notification::getReceiverType, "STAFF").eq(Notification::getReceiverId, 0L);
        }
        w.eq(Notification::getReadFlag, 0).set(Notification::getReadFlag, 1);
        notificationMapper.update(null, w);
    }
}
