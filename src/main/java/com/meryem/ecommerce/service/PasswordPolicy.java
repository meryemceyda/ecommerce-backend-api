package com.meryem.ecommerce.service;

import com.meryem.ecommerce.exception.InvalidPasswordException;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class PasswordPolicy {

    private static final Pattern BCRYPT_HASH =
            Pattern.compile("\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}");

    private PasswordPolicy() {
    }

    static boolean canVerify(String password) {
        return password != null && !password.isBlank() && password.length() <= 72
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    static boolean isBcryptHash(String value) {
        return value != null && BCRYPT_HASH.matcher(value).matches();
    }

    static void validateNewPassword(String password) {
        if (!canVerify(password) || password.codePointCount(0, password.length()) < 8
                || isBcryptHash(password)) {
            throw new InvalidPasswordException(
                    "Password must contain at least 8 characters, fit in 72 UTF-8 bytes and be a raw password"
            );
        }
    }
}
