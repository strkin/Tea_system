package com.tearoom.common;

public record LoginUser(Long id, String role, String name, Long memberId, String token) {
    public boolean isCustomer() { return "CUSTOMER".equals(role); }
    public boolean isManager() { return "STORE_MANAGER".equals(role); }
}
