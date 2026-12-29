package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.ChatCall;
import com.tearoom.entity.ChatConversation;
import com.tearoom.entity.ChatSignal;
import com.tearoom.entity.Member;
import com.tearoom.entity.Staff;
import com.tearoom.mapper.ChatCallMapper;
import com.tearoom.mapper.ChatSignalMapper;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.StaffMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 语音通话：呼叫状态机 + WebRTC 信令中转（offer / answer / candidate）。
 * 信令通过轮询收发，通话媒体为浏览器间 P2P 直连，服务端不经过音频流。
 * 状态：RINGING → ACCEPTED → ENDED；RINGING 可转 REJECTED / CANCELED / MISSED（45 秒无人接听）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatCallService {
    private final ChatCallMapper callMapper;
    private final ChatSignalMapper signalMapper;
    private final MemberMapper memberMapper;
    private final StaffMapper staffMapper;
    private final ChatService chatService;

    public static final int RING_TIMEOUT_SECONDS = 45;
    private static final int MAX_PAYLOAD_LEN = 20000;

    // ==================== 发起 / 查询 ====================

    public Map<String, Object> create(LoginUser user, Long conversationId) {
        if (conversationId == null) throw new BizException("缺少会话参数");
        ChatConversation conv = chatService.requireConversation(user, conversationId);
        expireRinging();
        Long active = callMapper.selectCount(new LambdaQueryWrapper<ChatCall>()
                .eq(ChatCall::getConversationId, conversationId)
                .in(ChatCall::getStatus, "RINGING", "ACCEPTED"));
        if (active != null && active > 0) throw new BizException("当前会话正在通话中，请稍后再试");

        ChatCall c = new ChatCall();
        c.setConversationId(conversationId);
        c.setCallerType(user.isCustomer() ? "MEMBER" : "STAFF");
        c.setCallerId(user.isCustomer() ? user.memberId() : user.id());
        c.setCallerName(user.isCustomer() ? memberName(user.memberId()) : staffName(user.id(), user.name()));
        if (ChatService.SERVICE.equals(conv.getConvType())) {
            if (user.isCustomer()) {
                // 顾客呼叫客服：所有客服/员工均可见响铃，先接听者成为接听方
                c.setCalleeType("STAFF");
            } else {
                c.setCalleeType("MEMBER");
                c.setCalleeId(conv.getMemberId());
                c.setCalleeName(memberName(conv.getMemberId()));
            }
        } else {
            Long other = Objects.equals(conv.getStaffLowId(), user.id()) ? conv.getStaffHighId() : conv.getStaffLowId();
            if (other == null) throw new BizException("会话信息不完整");
            c.setCalleeType("STAFF");
            c.setCalleeId(other);
            c.setCalleeName(staffName(other, "同事"));
        }
        c.setStatus("RINGING");
        c.setCreatedAt(LocalDateTime.now());
        callMapper.insert(c);
        return toCall(c, conv, user);
    }

    public Map<String, Object> detail(LoginUser user, Long callId) {
        expireRinging();
        ChatCall c = requireCall(callId);
        ChatConversation conv = chatService.requireConversation(user, c.getConversationId());
        return toCall(c, conv, user);
    }

    /** 当前用户需要接听的响铃（未超时、不是自己发起的） */
    public List<Map<String, Object>> incoming(LoginUser user) {
        expireRinging();
        List<ChatCall> ringing = callMapper.selectList(new LambdaQueryWrapper<ChatCall>()
                .eq(ChatCall::getStatus, "RINGING").orderByDesc(ChatCall::getId).last("limit 30"));
        List<Map<String, Object>> res = new ArrayList<>();
        for (ChatCall c : ringing) {
            if (isCaller(c, user)) continue;
            ChatConversation conv;
            try {
                conv = chatService.requireConversation(user, c.getConversationId());
            } catch (BizException e) {
                continue; // 无权访问该会话（如同事的内部会话）
            }
            if (user.isCustomer()) {
                // 顾客只接听客服/员工打来的电话
                if (!"STAFF".equals(c.getCallerType())) continue;
            } else {
                if (ChatService.SERVICE.equals(conv.getConvType())) {
                    // 客服只接听顾客打来的电话；员工打给顾客的电话不响给员工
                    if (!"MEMBER".equals(c.getCallerType())) continue;
                } else if (!Objects.equals(c.getCalleeId(), user.id())) {
                    continue;
                }
            }
            res.add(toCall(c, conv, user));
        }
        return res;
    }

    // ==================== 接听 / 拒绝 / 挂断 ====================

    public Map<String, Object> accept(LoginUser user, Long callId) {
        expireRinging();
        ChatCall c = requireCall(callId);
        ChatConversation conv = chatService.requireConversation(user, c.getConversationId());
        if (isCaller(c, user)) throw new BizException("不能接听自己发起的通话");
        if (!"RINGING".equals(c.getStatus())) throw new BizException("通话已结束或已被接听");
        String calleeType;
        Long calleeId;
        String calleeName;
        if (user.isCustomer()) {
            if (!"STAFF".equals(c.getCallerType())) throw new BizException(403, "无权接听该通话");
            calleeType = "MEMBER";
            calleeId = user.memberId();
            calleeName = memberName(calleeId);
        } else if (ChatService.SERVICE.equals(conv.getConvType())) {
            if (!"MEMBER".equals(c.getCallerType())) throw new BizException(403, "无权接听该通话");
            calleeType = "STAFF";
            calleeId = user.id();
            calleeName = staffName(user.id(), user.name());
        } else {
            if (!Objects.equals(c.getCalleeId(), user.id())) throw new BizException(403, "该通话不是呼叫你的");
            calleeType = "STAFF";
            calleeId = user.id();
            calleeName = staffName(user.id(), user.name());
        }
        int rows = callMapper.update(null, new LambdaUpdateWrapper<ChatCall>()
                .eq(ChatCall::getId, callId).eq(ChatCall::getStatus, "RINGING")
                .set(ChatCall::getStatus, "ACCEPTED")
                .set(ChatCall::getCalleeType, calleeType)
                .set(ChatCall::getCalleeId, calleeId)
                .set(ChatCall::getCalleeName, calleeName)
                .set(ChatCall::getAcceptedAt, LocalDateTime.now()));
        if (rows == 0) throw new BizException("通话已被接听或已结束");
        return toCall(requireCall(callId), conv, user);
    }

    /** 拒绝来电（响铃时）或挂断（通话中） */
    public Map<String, Object> end(LoginUser user, Long callId) {
        ChatCall c = requireCall(callId);
        ChatConversation conv = chatService.requireConversation(user, c.getConversationId());
        if ("RINGING".equals(c.getStatus())) {
            callMapper.update(null, new LambdaUpdateWrapper<ChatCall>()
                    .eq(ChatCall::getId, callId).eq(ChatCall::getStatus, "RINGING")
                    .set(ChatCall::getStatus, isCaller(c, user) ? "CANCELED" : "REJECTED")
                    .set(ChatCall::getEndedAt, LocalDateTime.now()));
        } else if ("ACCEPTED".equals(c.getStatus())) {
            if (!isCaller(c, user) && !isCallee(c, user)) throw new BizException(403, "无权结束该通话");
            callMapper.update(null, new LambdaUpdateWrapper<ChatCall>()
                    .eq(ChatCall::getId, callId).eq(ChatCall::getStatus, "ACCEPTED")
                    .set(ChatCall::getStatus, "ENDED")
                    .set(ChatCall::getEndedAt, LocalDateTime.now()));
        }
        return toCall(requireCall(callId), conv, user);
    }

    // ==================== 信令收发 ====================

    public List<Map<String, Object>> signals(LoginUser user, Long callId, Long afterId) {
        ChatCall c = requireCall(callId);
        chatService.requireConversation(user, c.getConversationId());
        long after = afterId == null ? 0L : afterId;
        List<ChatSignal> list = signalMapper.selectList(new LambdaQueryWrapper<ChatSignal>()
                .eq(ChatSignal::getCallId, callId).gt(ChatSignal::getId, after)
                .orderByAsc(ChatSignal::getId).last("limit 200"));
        List<Map<String, Object>> res = new ArrayList<>();
        for (ChatSignal s : list) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", s.getId());
            map.put("own", isMe(s, user));
            map.put("payload", s.getPayload());
            res.add(map);
        }
        return res;
    }

    public Map<String, Object> signal(LoginUser user, Long callId, String payload) {
        if (payload == null || payload.isBlank()) throw new BizException("信令内容不能为空");
        if (payload.length() > MAX_PAYLOAD_LEN) throw new BizException("信令内容过大");
        ChatCall c = requireCall(callId);
        chatService.requireConversation(user, c.getConversationId());
        if (!"RINGING".equals(c.getStatus()) && !"ACCEPTED".equals(c.getStatus())) throw new BizException("通话已结束");
        ChatSignal s = new ChatSignal();
        s.setCallId(callId);
        s.setSenderType(user.isCustomer() ? "MEMBER" : "STAFF");
        s.setSenderId(user.isCustomer() ? user.memberId() : user.id());
        s.setPayload(payload);
        s.setCreatedAt(LocalDateTime.now());
        signalMapper.insert(s);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", s.getId());
        res.put("createdAt", s.getCreatedAt());
        return res;
    }

    // ==================== 内部辅助 ====================

    private void expireRinging() {
        callMapper.update(null, new LambdaUpdateWrapper<ChatCall>()
                .eq(ChatCall::getStatus, "RINGING")
                .lt(ChatCall::getCreatedAt, LocalDateTime.now().minusSeconds(RING_TIMEOUT_SECONDS))
                .set(ChatCall::getStatus, "MISSED")
                .set(ChatCall::getEndedAt, LocalDateTime.now()));
    }

    private ChatCall requireCall(Long callId) {
        ChatCall c = callId == null ? null : callMapper.selectById(callId);
        if (c == null) throw new BizException("通话不存在");
        return c;
    }

    private boolean isCaller(ChatCall c, LoginUser user) {
        if (user.isCustomer()) return "MEMBER".equals(c.getCallerType()) && Objects.equals(c.getCallerId(), user.memberId());
        return "STAFF".equals(c.getCallerType()) && Objects.equals(c.getCallerId(), user.id());
    }

    private boolean isCallee(ChatCall c, LoginUser user) {
        if (user.isCustomer()) return "MEMBER".equals(c.getCalleeType()) && Objects.equals(c.getCalleeId(), user.memberId());
        return "STAFF".equals(c.getCalleeType()) && Objects.equals(c.getCalleeId(), user.id());
    }

    private boolean isMe(ChatSignal s, LoginUser user) {
        if (user.isCustomer()) return "MEMBER".equals(s.getSenderType()) && Objects.equals(s.getSenderId(), user.memberId());
        return "STAFF".equals(s.getSenderType()) && Objects.equals(s.getSenderId(), user.id());
    }

    private String memberName(Long memberId) {
        Member m = memberId == null ? null : memberMapper.selectById(memberId);
        return m == null ? "顾客" : m.getNickname();
    }

    private String staffName(Long staffId, String fallback) {
        Staff s = staffId == null ? null : staffMapper.selectById(staffId);
        return s == null ? (fallback == null ? "员工" : fallback) : s.getStaffName();
    }

    private Map<String, Object> toCall(ChatCall c, ChatConversation conv, LoginUser user) {
        boolean caller = isCaller(c, user);
        String peerName;
        if (caller) {
            if (c.getCalleeName() != null) {
                peerName = c.getCalleeName();
            } else if (ChatService.SERVICE.equals(conv.getConvType())) {
                if (user.isCustomer()) peerName = "在线客服";
                else peerName = memberName(conv.getMemberId());
            } else {
                Long other = Objects.equals(conv.getStaffLowId(), user.id()) ? conv.getStaffHighId() : conv.getStaffLowId();
                peerName = staffName(other, "同事");
            }
        } else {
            peerName = c.getCallerName();
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", c.getId());
        res.put("conversationId", c.getConversationId());
        res.put("status", c.getStatus());
        res.put("callerType", c.getCallerType());
        res.put("callerId", c.getCallerId());
        res.put("callerName", c.getCallerName());
        res.put("calleeType", c.getCalleeType());
        res.put("calleeId", c.getCalleeId());
        res.put("calleeName", c.getCalleeName());
        res.put("isCaller", caller);
        res.put("peerName", peerName);
        res.put("createdAt", c.getCreatedAt());
        res.put("acceptedAt", c.getAcceptedAt());
        res.put("endedAt", c.getEndedAt());
        return res;
    }
}
