package com.tearoom.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tearoom.common.BizException;
import com.tearoom.config.WechatProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 微信支付 v3 本地密码学逻辑单测（不访问微信网络） */
class WechatPayClientTest {

    @Test
    void jsapiPayParamsShouldCarryValidRsaSignature(@TempDir Path tempDir) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path keyFile = tempDir.resolve("apiclient_key.pem");
        Files.writeString(keyFile, pem, StandardCharsets.UTF_8);

        WechatProperties props = new WechatProperties();
        props.setAppId("wx_test_app");
        props.setPrivateKeyPath(keyFile.toString());
        WechatPayClient client = new WechatPayClient(props, new ObjectMapper());

        Map<String, Object> params = client.buildJsapiPayParams("wx_prepay_test");
        assertEquals("prepay_id=wx_prepay_test", params.get("package"));
        assertEquals("RSA", params.get("signType"));
        assertEquals("wx_test_app", props.getAppId());

        String message = "wx_test_app\n" + params.get("timeStamp") + "\n" + params.get("nonceStr")
                + "\n" + params.get("package") + "\n";
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(pair.getPublic());
        verifier.update(message.getBytes(StandardCharsets.UTF_8));
        assertTrue(verifier.verify(Base64.getDecoder().decode(String.valueOf(params.get("paySign")))),
                "payload signed by merchant private key must verify with its public key");
    }

    @Test
    void notifyWithoutSignatureHeadersShouldBeRejected() {
        WechatProperties props = new WechatProperties();
        WechatPayClient client = new WechatPayClient(props, new ObjectMapper());
        BizException ex = assertThrows(BizException.class,
                () -> client.verifyAndDecryptNotify(Map.of(), "{}"));
        assertEquals(401, ex.getCode());
        assertTrue(ex.getMessage().contains("签名头"));
    }
}
