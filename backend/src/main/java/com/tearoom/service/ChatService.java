package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Params;
import com.tearoom.entity.ChatConversation;
import com.tearoom.entity.ChatMessage;
import com.tearoom.entity.ChatRead;
import com.tearoom.entity.Member;
import com.tearoom.entity.Staff;
import com.tearoom.mapper.ChatConversationMapper;
import com.tearoom.mapper.ChatMessageMapper;
import com.tearoom.mapper.ChatReadMapper;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.StaffMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 客服会话：
 * SERVICE  顾客 ↔ 客服（门店员工）：每位会员一条会话，所有员工均可查看并回复，会员仅能看自己的；
 * INTERNAL 员工 ↔ 员工（同事会话）：仅两位参与者可见。
 * 已读状态用 t_chat_read 记录每个读者在每条会话上的已读游标。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {
    private final ChatConversationMapper convMapper;
    private final ChatMessageMapper msgMapper;
    private final ChatReadMapper readMapper;
    private final MemberMapper memberMapper;
    private final StaffMapper staffMapper;
    private final ContentAuditService contentAuditService;

    public static final String SERVICE = "SERVICE";
    public static final String INTERNAL = "INTERNAL";

    // ==================== 会话列表 / 未读 ====================

    public List<Map<String, Object>> conversations(LoginUser user) {
        List<Map<String, Object>> res = new ArrayList<>();
        for (ChatConversation c : accessibleConversations(user)) {
            res.add(toItem(c, user));
        }
        return res;
    }

    public long unreadCount(LoginUser user) {
        long sum = 0;
        for (ChatConversation c : accessibleConversations(user)) sum += unreadOf(c, user);
        return sum;
    }

    private List<ChatConversation> accessibleConversations(LoginUser user) {
        List<ChatConversation> list;
        if (user.isCustomer()) {
            if (user.memberId() == null) return new ArrayList<>();
            list = convMapper.selectList(new LambdaQueryWrapper<ChatConversation>()
                    .eq(ChatConversation::getConvType, SERVICE)
                    .eq(ChatConversation::getMemberId, user.memberId()));
        } else {
            List<ChatConversation> all = new ArrayList<>();
            // 顾客的客服会话仅客服（CUSTOMER_SERVICE）可见；店长/店员只能看到自己参与的同事会话
            if (isServiceAgent(user)) {
                all.addAll(convMapper.selectList(new LambdaQueryWrapper<ChatConversation>()
                        .eq(ChatConversation::getConvType, SERVICE)));
            }
            all.addAll(convMapper.selectList(new LambdaQueryWrapper<ChatConversation>()
                    .eq(ChatConversation::getConvType, INTERNAL)
                    .and(w -> w.eq(ChatConversation::getStaffLowId, user.id())
                            .or().eq(ChatConversation::getStaffHighId, user.id()))));
            list = all;
        }
        list.sort(Comparator.comparing((ChatConversation c) -> c.getLastTime() != null ? c.getLastTime() : c.getCreatedAt(),
                Comparator.nullsLast(Comparator.naturalOrder())).reversed());
        return list;
    }

    private Map<String, Object> toItem(ChatConversation c, LoginUser user) {
        String[] head = head(c, user);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", c.getId());
        item.put("type", c.getConvType());
        item.put("title", head[0]);
        item.put("subtitle", head[1]);
        item.put("lastContent", c.getLastContent());
        item.put("lastTime", c.getLastTime() != null ? c.getLastTime() : c.getCreatedAt());
        item.put("unreadCount", unreadOf(c, user));
        return item;
    }

    // ==================== 顾客入口 / 员工发起 ====================

    /** 顾客获取自己的客服会话（不存在则创建）并返回详情 */
    public Map<String, Object> serviceConversation(LoginUser user) {
        if (!user.isCustomer()) throw new BizException(403, "仅顾客可使用该入口");
        if (user.memberId() == null) throw new BizException("当前账号未绑定会员");
        ChatConversation c = getOrCreateService(user.memberId());
        return detail(user, c.getId());
    }

    /**
     * 发起会话：所有员工均可发起同事会话（INTERNAL，客服↔店员↔店长互相联系）；
     * 仅客服（CUSTOMER_SERVICE）可发起与顾客的客服会话（SERVICE）。
     */
    public Map<String, Object> startConversation(LoginUser user, Map<String, Object> body) {
        if (user.isCustomer()) throw new BizException(403, "仅员工可发起会话");
        String type = body.get("type") == null ? "" : String.valueOf(body.get("type")).toUpperCase();
        ChatConversation c;
        if (SERVICE.equals(type)) {
            if (!isServiceAgent(user)) throw new BizException(403, "仅客服可联系顾客");
            Long memberId = Params.toLong(body.get("memberId"));
            if (memberId == null) throw new BizException("请选择要联系的顾客");
            Member m = memberMapper.selectById(memberId);
            if (m == null || m.getStatus() == null || m.getStatus() != 1) throw new BizException("顾客不存在或已停用");
            c = getOrCreateService(memberId);
        } else if (INTERNAL.equals(type)) {
            Long staffId = Params.toLong(body.get("staffId"));
            if (staffId == null) throw new BizException("请选择要联系的店员");
            if (Objects.equals(staffId, user.id())) throw new BizException("不能与自己发起会话");
            Staff s = staffMapper.selectById(staffId);
            if (s == null || s.getStatus() == null || s.getStatus() != 1) throw new BizException("员工不存在或已停用");
            c = getOrCreateInternal(user.id(), staffId);
        } else {
            throw new BizException("不支持的会话类型");
        }
        return detail(user, c.getId());
    }

    private ChatConversation getOrCreateService(Long memberId) {
        ChatConversation c = convMapper.selectOne(new LambdaQueryWrapper<ChatConversation>()
                .eq(ChatConversation::getConvType, SERVICE).eq(ChatConversation::getMemberId, memberId).last("limit 1"));
        if (c != null) return c;
        c = new ChatConversation();
        c.setConvType(SERVICE);
        c.setMemberId(memberId);
        LocalDateTime now = LocalDateTime.now();
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        try {
            convMapper.insert(c);
            return c;
        } catch (DuplicateKeyException e) {
            return convMapper.selectOne(new LambdaQueryWrapper<ChatConversation>()
                    .eq(ChatConversation::getConvType, SERVICE).eq(ChatConversation::getMemberId, memberId).last("limit 1"));
        }
    }

    private ChatConversation getOrCreateInternal(Long a, Long b) {
        long low = Math.min(a, b), high = Math.max(a, b);
        ChatConversation c = convMapper.selectOne(new LambdaQueryWrapper<ChatConversation>()
                .eq(ChatConversation::getConvType, INTERNAL)
                .eq(ChatConversation::getStaffLowId, low).eq(ChatConversation::getStaffHighId, high).last("limit 1"));
        if (c != null) return c;
        c = new ChatConversation();
        c.setConvType(INTERNAL);
        c.setStaffLowId(low);
        c.setStaffHighId(high);
        LocalDateTime now = LocalDateTime.now();
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        try {
            convMapper.insert(c);
            return c;
        } catch (DuplicateKeyException e) {
            return convMapper.selectOne(new LambdaQueryWrapper<ChatConversation>()
                    .eq(ChatConversation::getConvType, INTERNAL)
                    .eq(ChatConversation::getStaffLowId, low).eq(ChatConversation::getStaffHighId, high).last("limit 1"));
        }
    }

    // ==================== 会话详情 / 发送消息 ====================

    public Map<String, Object> detail(LoginUser user, Long id) {
        ChatConversation c = requireConversation(user, id);
        List<ChatMessage> list = msgMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, id).orderByAsc(ChatMessage::getId));
        if (!list.isEmpty()) markRead(c.getId(), user, list.get(list.size() - 1).getId());
        String[] head = head(c, user);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", c.getId());
        res.put("type", c.getConvType());
        res.put("title", head[0]);
        res.put("subtitle", head[1]);
        // 对方已读游标：用于给当前用户发出的消息标注 已读/未读
        long otherCursor = otherReadCursor(c, user);
        List<Map<String, Object>> msgs = new ArrayList<>();
        for (ChatMessage m : list) {
            Map<String, Object> mm = toMsg(m, user);
            if (Boolean.TRUE.equals(mm.get("mine"))) mm.put("read", m.getId() != null && m.getId() <= otherCursor);
            msgs.add(mm);
        }
        res.put("messages", msgs);
        return res;
    }

    /**
     * 对方（收件方）已读游标：
     * - 顾客视角：任一客服（STAFF）已读的最大游标；
     * - 客服视角（顾客会话）：该顾客（MEMBER）的已读游标；
     * - 同事会话：对方员工的已读游标。
     */
    private long otherReadCursor(ChatConversation c, LoginUser user) {
        List<ChatRead> reads = readMapper.selectList(new LambdaQueryWrapper<ChatRead>()
                .eq(ChatRead::getConversationId, c.getId()));
        long cursor = 0L;
        for (ChatRead r : reads) {
            if (r.getLastReadMessageId() == null) continue;
            if (user.isCustomer()) {
                if ("STAFF".equals(r.getReaderType())) cursor = Math.max(cursor, r.getLastReadMessageId());
            } else if (SERVICE.equals(c.getConvType())) {
                if ("MEMBER".equals(r.getReaderType())) cursor = Math.max(cursor, r.getLastReadMessageId());
            } else {
                if ("STAFF".equals(r.getReaderType()) && !Objects.equals(r.getReaderId(), user.id())) {
                    cursor = Math.max(cursor, r.getLastReadMessageId());
                }
            }
        }
        return cursor;
    }

    public Map<String, Object> send(LoginUser user, Long id, String content) {
        if (content == null || content.trim().isEmpty()) throw new BizException("请输入消息内容");
        String text = content.trim();
        if (text.length() > 1000) throw new BizException("单条消息不能超过 1000 字");
        ChatConversation c = requireConversation(user, id);
        // 公序良俗内容审核：命中敏感词/违规模式时拒绝发送、记录拦截并返回 422 警告
        contentAuditService.checkOrThrow(text, user, id);

        ChatMessage m = new ChatMessage();
        m.setConversationId(id);
        if (user.isCustomer()) {
            m.setSenderType("MEMBER");
            m.setSenderId(user.memberId());
            Member mem = memberMapper.selectById(user.memberId());
            m.setSenderName(mem == null ? "顾客" : mem.getNickname());
        } else {
            m.setSenderType("STAFF");
            m.setSenderId(user.id());
            Staff st = staffMapper.selectById(user.id());
            m.setSenderName(st == null ? user.name() : st.getStaffName());
        }
        m.setContent(text);
        LocalDateTime now = LocalDateTime.now();
        m.setCreatedAt(now);
        msgMapper.insert(m);

        c.setLastContent(text.length() > 120 ? text.substring(0, 120) + "…" : text);
        c.setLastTime(now);
        convMapper.updateById(c);
        // 发送方自己的已读游标同步推进到这条消息
        markRead(id, user, m.getId());
        return toMsg(m, user);
    }

    /** 把当前用户所有可访问会话标为已读 */
    public void readAll(LoginUser user) {
        for (ChatConversation c : accessibleConversations(user)) {
            ChatMessage last = msgMapper.selectOne(new LambdaQueryWrapper<ChatMessage>()
                    .eq(ChatMessage::getConversationId, c.getId()).orderByDesc(ChatMessage::getId).last("limit 1"));
            if (last != null) markRead(c.getId(), user, last.getId());
        }
    }

    // ==================== 通讯录（员工发起会话用） ====================

    public Map<String, Object> contacts(LoginUser user) {
        if (user.isCustomer()) throw new BizException(403, "仅员工可查看通讯录");
        List<Map<String, Object>> members = new ArrayList<>();
        // 所有员工都可联系同事（客服/店员/店长）；仅客服可联系顾客，因此顾客列表只返回给客服
        if (isServiceAgent(user)) {
            for (Member m : memberMapper.selectList(new LambdaQueryWrapper<Member>()
                    .eq(Member::getStatus, 1).orderByAsc(Member::getId))) {
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("id", m.getId());
                it.put("nickname", m.getNickname());
                it.put("phone", m.getPhone());
                it.put("label", m.getNickname() + "（" + m.getPhone() + "）");
                members.add(it);
            }
        }
        List<Map<String, Object>> staff = new ArrayList<>();
        for (Staff s : staffMapper.selectList(new LambdaQueryWrapper<Staff>()
                .eq(Staff::getStatus, 1).orderByAsc(Staff::getId))) {
            if (Objects.equals(s.getId(), user.id())) continue;
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", s.getId());
            it.put("name", s.getStaffName());
            it.put("role", s.getRole());
            it.put("roleName", roleName(s.getRole()));
            it.put("phone", s.getPhone());
            it.put("label", staffTitle(s));
            staff.add(it);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("members", members);
        res.put("staff", staff);
        return res;
    }

    // ==================== 内部辅助 ====================

    public ChatConversation requireConversation(LoginUser user, Long id) {
        ChatConversation c = id == null ? null : convMapper.selectById(id);
        if (c == null) throw new BizException("会话不存在");
        if (user.isCustomer()) {
            if (!SERVICE.equals(c.getConvType()) || user.memberId() == null || !Objects.equals(user.memberId(), c.getMemberId()))
                throw new BizException(403, "无权查看该会话");
        } else if (SERVICE.equals(c.getConvType())) {
            // 顾客发给客服的消息仅客服角色可见，店长/店员无权查看或回复
            if (!isServiceAgent(user)) throw new BizException(403, "仅客服可查看顾客客服消息");
        } else if (INTERNAL.equals(c.getConvType())) {
            if (!Objects.equals(c.getStaffLowId(), user.id()) && !Objects.equals(c.getStaffHighId(), user.id()))
                throw new BizException(403, "无权查看该会话");
        } else {
            throw new BizException(403, "无权查看该会话");
        }
        return c;
    }

    /** 是否为客服角色（CUSTOMER_SERVICE）：顾客客服会话仅该角色可见与回复 */
    private boolean isServiceAgent(LoginUser user) {
        return !user.isCustomer() && "CUSTOMER_SERVICE".equals(user.role());
    }

    private String readerType(LoginUser user) {
        return user.isCustomer() ? "MEMBER" : "STAFF";
    }

    private Long readerId(LoginUser user) {
        return user.isCustomer() ? user.memberId() : user.id();
    }

    private long cursorOf(Long convId, LoginUser user) {
        ChatRead r = readMapper.selectOne(new LambdaQueryWrapper<ChatRead>()
                .eq(ChatRead::getConversationId, convId)
                .eq(ChatRead::getReaderType, readerType(user))
                .eq(ChatRead::getReaderId, readerId(user)).last("limit 1"));
        return r == null || r.getLastReadMessageId() == null ? 0L : r.getLastReadMessageId();
    }

    private void markRead(Long convId, LoginUser user, long upToId) {
        if (upToId <= 0) return;
        String rt = readerType(user);
        Long rid = readerId(user);
        ChatRead r = readMapper.selectOne(new LambdaQueryWrapper<ChatRead>()
                .eq(ChatRead::getConversationId, convId).eq(ChatRead::getReaderType, rt)
                .eq(ChatRead::getReaderId, rid).last("limit 1"));
        if (r == null) {
            r = new ChatRead();
            r.setConversationId(convId);
            r.setReaderType(rt);
            r.setReaderId(rid);
            r.setLastReadMessageId(upToId);
            r.setUpdatedAt(LocalDateTime.now());
            try {
                readMapper.insert(r);
                return;
            } catch (DuplicateKeyException e) {
                r = readMapper.selectOne(new LambdaQueryWrapper<ChatRead>()
                        .eq(ChatRead::getConversationId, convId).eq(ChatRead::getReaderType, rt)
                        .eq(ChatRead::getReaderId, rid).last("limit 1"));
                if (r == null) return;
            }
        }
        if (r.getLastReadMessageId() == null || r.getLastReadMessageId() < upToId) {
            r.setLastReadMessageId(upToId);
            r.setUpdatedAt(LocalDateTime.now());
            readMapper.updateById(r);
        }
    }

    private long unreadOf(ChatConversation c, LoginUser user) {
        long cursor = cursorOf(c.getId(), user);
        LambdaQueryWrapper<ChatMessage> w = new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, c.getId())
                .gt(ChatMessage::getId, cursor);
        if (user.isCustomer()) {
            w.eq(ChatMessage::getSenderType, "STAFF");
        } else if (SERVICE.equals(c.getConvType())) {
            w.eq(ChatMessage::getSenderType, "MEMBER");
        } else {
            w.ne(ChatMessage::getSenderId, user.id());
        }
        Long cnt = msgMapper.selectCount(w);
        return cnt == null ? 0 : cnt;
    }

    private Map<String, Object> toMsg(ChatMessage m, LoginUser user) {
        boolean mine = user.isCustomer()
                ? "MEMBER".equals(m.getSenderType())
                : ("STAFF".equals(m.getSenderType()) && Objects.equals(m.getSenderId(), user.id()));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", m.getId());
        map.put("senderType", m.getSenderType());
        map.put("senderId", m.getSenderId());
        map.put("senderName", m.getSenderName());
        // 员工消息附带角色与联系电话，客服展示时在姓名后追加“（电话）”
        String senderRole = null;
        String senderPhone = null;
        if ("STAFF".equals(m.getSenderType())) {
            Staff st = staffMapper.selectById(m.getSenderId());
            if (st != null) {
                senderRole = st.getRole();
                senderPhone = st.getPhone();
            }
        }
        map.put("senderRole", senderRole);
        map.put("senderPhone", senderPhone);
        map.put("content", m.getContent());
        map.put("createdAt", m.getCreatedAt());
        map.put("mine", mine);
        // 发出消息的已读状态：默认未读，detail 中按对方已读游标计算；非本人消息不展示
        map.put("read", mine ? Boolean.FALSE : null);
        return map;
    }

    private String roleName(String role) {
        if ("STORE_MANAGER".equals(role)) return "店长";
        if ("CLERK".equals(role)) return "店员";
        if ("CUSTOMER_SERVICE".equals(role)) return "客服";
        return "员工";
    }

    private String staffTitle(Staff s) {
        String rn = roleName(s.getRole());
        String sn = s.getStaffName() == null ? rn : s.getStaffName();
        String title = sn.contains(rn) ? sn : sn + "（" + rn + "）";
        // 所有客服统一在名称后追加联系电话
        if ("CUSTOMER_SERVICE".equals(s.getRole()) && s.getPhone() != null && !s.getPhone().isBlank()) {
            title = title + "（" + s.getPhone().trim() + "）";
        }
        return title;
    }

    /** 门店客服电话：取启用中的客服（CUSTOMER_SERVICE）员工手机号，用于顾客端“在线客服（电话）”展示 */
    private String serviceHotlinePhone() {
        Staff s = staffMapper.selectOne(new LambdaQueryWrapper<Staff>()
                .eq(Staff::getRole, "CUSTOMER_SERVICE").eq(Staff::getStatus, 1)
                .isNotNull(Staff::getPhone).ne(Staff::getPhone, "")
                .orderByAsc(Staff::getId).last("limit 1"));
        return s == null || s.getPhone() == null || s.getPhone().isBlank() ? null : s.getPhone().trim();
    }

    /** 会话标题 [0] 与副标题 [1]，按查看者视角不同 */
    private String[] head(ChatConversation c, LoginUser user) {
        if (SERVICE.equals(c.getConvType())) {
            if (user.isCustomer()) {
                // 顾客端客服标题追加客服联系电话后缀：在线客服（139xxxxxxxx）
                String phone = serviceHotlinePhone();
                String title = phone == null ? "在线客服" : "在线客服（" + phone + "）";
                return new String[]{title, "订厢、存茶、充值、退款等问题都可以咨询"};
            }
            Member m = c.getMemberId() == null ? null : memberMapper.selectById(c.getMemberId());
            if (m != null) return new String[]{m.getNickname() + "（" + m.getPhone() + "）", "顾客咨询"};
            return new String[]{"顾客", "顾客咨询"};
        }
        Long otherId = Objects.equals(c.getStaffLowId(), user.id()) ? c.getStaffHighId() : c.getStaffLowId();
        Staff s = otherId == null ? null : staffMapper.selectById(otherId);
        if (s != null) return new String[]{staffTitle(s), "同事会话"};
        return new String[]{"同事会话", ""};
    }
}
