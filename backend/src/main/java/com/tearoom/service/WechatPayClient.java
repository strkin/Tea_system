package com.tearoom.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tearoom.common.BizException;
import com.tearoom.config.WechatProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信支付 APIv3 原生实现（仅依赖 JDK + Jackson，不引入第三方 SDK）：
 * - 商户请求签名 WECHATPAY2-SHA256-RSA2048
 * - JSAPI / NATIVE 统一下单、查单、关单
 * - 退款申请
 * - 支付结果回调验签（平台证书）+ AES-256-GCM 解密
 * 文档：https://pay.weixin.qq.com/docs/merchant/apis/jsapi-payment/direct-jsons/jsapi-prepay.html
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WechatPayClient {
    private final WechatProperties props;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final SecureRandom random = new SecureRandom();
    private volatile PrivateKey merchantKey;
    private volatile PublicKey platformKey;

    // ==================== 下单 ====================

    public Map<String, Object> createJsapi(String payNo, String description, long totalFen, String openid) {
        Map<String, Object> body = baseOrderBody(payNo, description, totalFen);
        body.put("payer", Map.of("openid", openid));
        return execute("POST", "/v3/pay/transactions/jsapi", body);
    }

    public Map<String, Object> createNative(String payNo, String description, long totalFen) {
        Map<String, Object> body = baseOrderBody(payNo, description, totalFen);
        return execute("POST", "/v3/pay/transactions/native", body);
    }

    private Map<String, Object> baseOrderBody(String payNo, String description, long totalFen) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", props.getAppId());
        body.put("mchid", props.getMchId());
        body.put("description", description);
        body.put("out_trade_no", payNo);
        body.put("notify_url", props.getNotifyUrl());
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", totalFen);
        amount.put("currency", "CNY");
        body.put("amount", amount);
        return body;
    }

    /** 生成小程序 wx.requestPayment 所需参数（RSA 签名） */
    public Map<String, Object> buildJsapiPayParams(String prepayId) {
        String timeStamp = String.valueOf(Instant.now().getEpochSecond());
        String nonceStr = nonce(32);
        String pkg = "prepay_id=" + prepayId;
        String message = props.getAppId() + "\n" + timeStamp + "\n" + nonceStr + "\n" + pkg + "\n";
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("timeStamp", timeStamp);
        res.put("nonceStr", nonceStr);
        res.put("package", pkg);
        res.put("signType", "RSA");
        res.put("paySign", sign(message));
        return res;
    }

    // ==================== 查询 / 关单 / 退款 ====================

    public Map<String, Object> queryOrder(String payNo) {
        return execute("GET", "/v3/pay/transactions/out-trade-no/" + payNo + "?mchid=" + props.getMchId(), null);
    }

    public void closeOrder(String payNo) {
        execute("POST", "/v3/pay/transactions/out-trade-no/" + payNo + "/close", Map.of("mchid", props.getMchId()));
    }

    public Map<String, Object> refund(String payNo, String refundNo, long totalFen, long refundFen, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("out_trade_no", payNo);
        body.put("out_refund_no", refundNo);
        if (reason != null && !reason.isBlank()) body.put("reason", reason);
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("refund", refundFen);
        amount.put("total", totalFen);
        amount.put("currency", "CNY");
        body.put("amount", amount);
        return execute("POST", "/v3/refund/domestic/refunds", body);
    }

    // ==================== 回调验签与解密 ====================

    /**
     * 校验微信支付回调签名并解密 resource，返回明文业务数据（附加 _eventType 字段）
     */
    public Map<String, Object> verifyAndDecryptNotify(Map<String, String> headers, String body) {
        String timestamp = header(headers, "Wechatpay-Timestamp");
        String nonce = header(headers, "Wechatpay-Nonce");
        String signature = header(headers, "Wechatpay-Signature");
        if (isBlank(timestamp) || isBlank(nonce) || isBlank(signature)) {
            throw new BizException(401, "微信支付回调缺少签名头");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException e) {
            throw new BizException(401, "微信支付回调时间戳格式错误");
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > 300) {
            throw new BizException(401, "微信支付回调已过期");
        }
        try {
            String message = timestamp + "\n" + nonce + "\n" + body + "\n";
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(platformPublicKey());
            verifier.update(message.getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(Base64.getDecoder().decode(signature.trim()))) {
                throw new BizException(401, "微信支付回调验签失败");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(401, "微信支付回调验签异常：" + e.getMessage());
        }
        try {
            Map<String, Object> root = objectMapper.readValue(body, new TypeReference<Map<String, Object>>() {});
            Map<String, Object> resource = asMap(root.get("resource"));
            if (resource == null) throw new BizException("微信支付回调缺少 resource");
            String ciphertext = str(resource.get("ciphertext"));
            String resourceNonce = str(resource.get("nonce"));
            String associatedData = str(resource.get("associated_data"));
            if (ciphertext == null || resourceNonce == null) throw new BizException("微信支付回调 resource 不完整");
            byte[] keyBytes = (props.getApiV3Key() == null ? "" : props.getApiV3Key()).getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length != 32) throw new BizException("WECHAT_API_V3_KEY 必须为 32 字节");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new GCMParameterSpec(128, resourceNonce.getBytes(StandardCharsets.UTF_8)));
            if (associatedData != null && !associatedData.isEmpty()) {
                cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            }
            byte[] plain = cipher.doFinal(Base64.getDecoder().decode(ciphertext));
            Map<String, Object> data = objectMapper.readValue(new String(plain, StandardCharsets.UTF_8),
                    new TypeReference<Map<String, Object>>() {});
            data.put("_eventType", root.get("event_type"));
            return data;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("微信支付回调解密失败：" + e.getMessage());
        }
    }

    // ==================== 签名 / HTTP / 证书 ====================

    /**
     * 生成 WECHATPAY2-SHA256-RSA2048 签名值
     */
    public String sign(String message) {
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(merchantPrivateKey());
            signer.update(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("微信支付签名失败：" + e.getMessage());
        }
    }

    private Map<String, Object> execute(String method, String urlPath, Map<String, Object> body) {
        try {
            String json = body == null ? "" : objectMapper.writeValueAsString(body);
            String timestamp = String.valueOf(Instant.now().getEpochSecond());
            String nonce = nonce(32);
            String message = method + "\n" + urlPath + "\n" + timestamp + "\n" + nonce + "\n" + json + "\n";
            String signature = sign(message);
            String auth = "WECHATPAY2-SHA256-RSA2048 mchid=\"" + props.getMchId()
                    + "\",nonce_str=\"" + nonce + "\",timestamp=\"" + timestamp
                    + "\",serial_no=\"" + props.getMerchantSerialNumber()
                    + "\",signature=\"" + signature + "\"";
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(props.getPayBaseUrl() + urlPath))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", auth)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "tea-room-system/1.0");
            if (json.isEmpty()) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String respBody = response.body();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BizException("微信支付接口错误（HTTP " + response.statusCode() + "）：" + apiMessage(respBody));
            }
            if (respBody == null || respBody.isBlank()) return new LinkedHashMap<>();
            return objectMapper.readValue(respBody, new TypeReference<Map<String, Object>>() {});
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("微信支付请求被中断");
        } catch (Exception e) {
            throw new BizException("微信支付请求失败：" + e.getMessage());
        }
    }

    private String apiMessage(String body) {
        if (body == null || body.isBlank()) return "空响应";
        try {
            Map<String, Object> map = objectMapper.readValue(body, new TypeReference<Map<String, Object>>() {});
            Object message = map.get("message");
            Object code = map.get("code");
            return (code == null ? "" : code + " - ") + (message == null ? body : message);
        } catch (Exception e) {
            return body.length() > 300 ? body.substring(0, 300) : body;
        }
    }

    private PrivateKey merchantPrivateKey() {
        PrivateKey key = merchantKey;
        if (key != null) return key;
        synchronized (this) {
            if (merchantKey != null) return merchantKey;
            try {
                String pem = Files.readString(Path.of(props.getPrivateKeyPath()), StandardCharsets.UTF_8);
                String base64 = pem.replaceAll("-----BEGIN [^-]+-----", "")
                        .replaceAll("-----END [^-]+-----", "")
                        .replaceAll("\\s", "");
                byte[] der = Base64.getDecoder().decode(base64);
                merchantKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
                return merchantKey;
            } catch (Exception e) {
                throw new BizException("商户私钥加载失败，请检查 WECHAT_PRIVATE_KEY_PATH：" + e.getMessage());
            }
        }
    }

    private PublicKey platformPublicKey() {
        PublicKey key = platformKey;
        if (key != null) return key;
        synchronized (this) {
            if (platformKey != null) return platformKey;
            try {
                if (isBlank(props.getPlatformCertPath())) {
                    throw new BizException("未配置微信支付平台证书（WECHAT_PLATFORM_CERT_PATH），无法验证回调");
                }
                byte[] certBytes = Files.readAllBytes(Path.of(props.getPlatformCertPath()));
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certBytes));
                platformKey = cert.getPublicKey();
                return platformKey;
            } catch (BizException e) {
                throw e;
            } catch (Exception e) {
                throw new BizException("微信支付平台证书加载失败，请检查 WECHAT_PLATFORM_CERT_PATH：" + e.getMessage());
            }
        }
    }

    private String nonce(int len) {
        byte[] bytes = new byte[len];
        random.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(len);
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (byte b : bytes) sb.append(chars.charAt((b & 0x7fffffff) % chars.length()));
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null) return null;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
