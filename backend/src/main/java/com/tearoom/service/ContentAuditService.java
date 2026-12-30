package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.MessageAudit;
import com.tearoom.mapper.MessageAuditMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 消息内容审核（公序良俗审查）。
 *
 * 规则：
 *  1. 发送前先做文本归一化：全角转半角、转小写、去掉空格/标点/符号等干扰字符（防止“傻 逼”“傻*逼”之类绕过）；
 *  2. 按类别匹配敏感词库与正则模式（辱骂侮辱、色情低俗、暴力威胁、赌博毒品、违规广告、封建迷信、歧视言论、违法违规等）；
 *  3. 命中后拒绝发送（业务码 422），向发送者返回明确警告，并把发送人、会话、原文、类别、命中词写入 t_message_audit 供店长审查。
 */
@Service
@RequiredArgsConstructor
public class ContentAuditService {
    private final MessageAuditMapper messageAuditMapper;

    /** 审核结果 */
    public static class AuditResult {
        public final boolean blocked;
        public final String category;
        public final String matchedTerm;

        AuditResult(boolean blocked, String category, String matchedTerm) {
            this.blocked = blocked;
            this.category = category;
            this.matchedTerm = matchedTerm;
        }
    }

    private record CompiledRule(String category, List<String> terms, List<Pattern> patterns) {}

    private static final AuditResult ALLOWED = new AuditResult(false, null, null);

    private static final List<CompiledRule> RULES = buildRules();

    private static List<CompiledRule> buildRules() {
        List<CompiledRule> rules = new ArrayList<>();
        rules.add(rule("辱骂侮辱",
                List.of("傻逼", "傻b", "煞笔", "沙比", "操你妈", "草泥马", "日你妈", "你妈的", "他妈的", "去死",
                        "死全家", "你妈死了", "nmsl", "贱人", "婊子", "狗东西", "畜生", "人渣", "脑残", "智障",
                        "王八蛋", "狗娘养", "杂种", "滚蛋"),
                List.of()));
        rules.add(rule("色情低俗",
                List.of("约炮", "一夜情", "裸聊", "裸照", "色情", "黄色网站", "黄片", "毛片", "a片", "做爱",
                        "性交", "强奸", "迷奸", "嫖娼", "卖淫", "招嫖", "援交", "淫秽", "情色"),
                List.of()));
        rules.add(rule("暴力威胁",
                List.of("弄死你", "杀了你", "杀你全家", "打死你", "砍死", "砍人", "血腥", "恐怖袭击", "炸弹",
                        "买枪", "卖枪", "枪支交易", "报复社会", "同归于尽"),
                List.of()));
        rules.add(rule("赌博毒品",
                List.of("赌博", "赌场", "网上赌", "百家乐", "六合彩", "赌球", "博彩", "毒品", "冰毒", "海洛因",
                        "大麻", "摇头丸", "吸毒", "贩毒", "制毒", "麻古", "可卡因"),
                List.of()));
        rules.add(rule("违规广告",
                List.of("加微信", "加我微信", "加vx", "加我v", "私加", "兼职刷单", "刷单", "套现", "高利贷",
                        "无抵押贷款", "裸贷", "校园贷", "代开发票", "办假证", "办证刻章", "稳赚不赔", "日赚",
                        "秒下款", "百分百下款"),
                List.of()));
        rules.add(rule("封建迷信",
                List.of("算命", "看相", "占卜", "做法事", "转运符", "驱邪", "跳大神", "风水大师", "改命",
                        "下降头", "巫术"),
                List.of()));
        rules.add(rule("歧视言论",
                List.of("娘炮", "死胖子", "丑八怪", "土包子", "乡巴佬", "死残废"),
                List.of(Pattern.compile("(?:女人|男人|外地人|农村人|残疾人|穷人).{0,8}(?:都|就该|没一个|全是)"))));
        rules.add(rule("违法违规",
                List.of("代考", "替考", "代写论文", "论文代写", "买卖身份证", "出售个人信息", "买卖个人信息",
                        "偷拍", "迷药", "听话水", "卖肾", "卖卵", "代孕"),
                List.of()));
        return rules;
    }

    private static CompiledRule rule(String category, List<String> terms, List<Pattern> patterns) {
        List<String> compactTerms = new ArrayList<>();
        for (String t : terms) compactTerms.add(normalize(t));
        return new CompiledRule(category, compactTerms, patterns);
    }

    /** 文本归一化：全角转半角、小写、只保留字母数字与汉字，消除空格/符号插入式绕过 */
    private static String normalize(String content) {
        if (content == null) return "";
        StringBuilder sb = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c >= '\uFF01' && c <= '\uFF5E') c = (char) (c - 0xFEE0);
            if (c == '\u3000') c = ' ';
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** 纯文本审核（不落库） */
    public AuditResult audit(String content) {
        String text = normalize(content);
        if (text.isEmpty()) return ALLOWED;
        for (CompiledRule rule : RULES) {
            for (String term : rule.terms()) {
                if (!term.isEmpty() && text.contains(term)) {
                    return new AuditResult(true, rule.category(), term);
                }
            }
            for (Pattern p : rule.patterns()) {
                Matcher m = p.matcher(text);
                if (m.find()) {
                    return new AuditResult(true, rule.category(), m.group());
                }
            }
        }
        return ALLOWED;
    }

    /**
     * 发送前审核：命中违规内容时写入拦截记录并抛出 422 警告异常，消息不会被发送。
     */
    public void checkOrThrow(String content, LoginUser user, Long conversationId) {
        AuditResult r = audit(content);
        if (!r.blocked) return;
        String warning = "消息未发送：内容包含「" + r.category + "」类不当信息，违背公序良俗，请文明发言。";
        MessageAudit a = new MessageAudit();
        boolean customer = user.isCustomer();
        a.setSenderType(customer ? "MEMBER" : "STAFF");
        a.setSenderId(customer ? (user.memberId() == null ? 0L : user.memberId()) : user.id());
        a.setSenderName(user.name());
        a.setConversationId(conversationId);
        a.setContent(content.length() > 1000 ? content.substring(0, 1000) : content);
        a.setCategory(r.category);
        a.setMatchedTerm(r.matchedTerm != null && r.matchedTerm.length() > 60 ? r.matchedTerm.substring(0, 60) : r.matchedTerm);
        a.setWarning(warning);
        a.setCreatedAt(LocalDateTime.now());
        messageAuditMapper.insert(a);
        throw new BizException(422, warning);
    }

    /** 最新的拦截记录（店长查看） */
    public List<MessageAudit> recent(Integer limit) {
        int l = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        return messageAuditMapper.selectList(new LambdaQueryWrapper<MessageAudit>()
                .orderByDesc(MessageAudit::getId).last("limit " + l));
    }
}
