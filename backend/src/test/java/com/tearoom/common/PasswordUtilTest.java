package com.tearoom.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordUtilTest {

    @Test
    void pbkdf2HashShouldBeSaltedAndVerifiable() {
        String h1 = PasswordUtil.hash("secret123");
        String h2 = PasswordUtil.hash("secret123");
        assertTrue(h1.startsWith("pbkdf2$120000$"));
        assertNotEquals(h1, h2, "same password must produce different salted hashes");
        assertTrue(PasswordUtil.matches("secret123", h1));
        assertFalse(PasswordUtil.matches("wrong-pass", h1));
        assertFalse(PasswordUtil.isLegacy(h1));
    }

    @Test
    void legacySha256HashShouldStillVerifyAndBeMarkedLegacy() {
        // 旧版静态盐 SHA-256("tea2026" + "123456")
        String legacy = "178af6a925599a8a87f4d9a3b54e96a1ee288233f716214480d30dc27e511dbb";
        assertTrue(PasswordUtil.matches("123456", legacy));
        assertFalse(PasswordUtil.matches("wrong", legacy));
        assertTrue(PasswordUtil.isLegacy(legacy));
    }
}
