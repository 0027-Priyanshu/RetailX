package com.retailhigh.security;

public interface PasswordHashingService {

    String hash(CharSequence rawPassword);

    boolean matches(CharSequence rawPassword, String encodedHash);
}
