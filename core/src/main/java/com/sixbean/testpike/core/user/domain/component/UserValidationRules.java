package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.regex.Pattern;


public final class UserValidationRules {

    
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{8,64}$");
    
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private UserValidationRules() {
    }

    
    public static void validatePassword(String password, String label) {
        if (password == null || !PASSWORD_PATTERN.matcher(password).matches()) {
            throw new ServiceException(label + "需为 8~64 位且同时包含字母和数字——请调整后再提交，格式：长度 8~64，至少含 1 个字母与 1 个数字，可混用符号", // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("user.account.password_format", label);
        }
    }

    
    public static void validateRole(int role) {
        if (role < 1 || role > 4) {
            throw new ServiceException("角色仅支持 1=测试人员 2=测试负责人 3=开发人员 4=系统管理员——请在「用户管理」的「新增用户」或「编辑用户」表单把「角色」改为上述之一后保存", // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("user.account.role_unsupported", role);
        }
    }

    
    public static boolean isValidEmail(String email) {
        return email == null || EMAIL_PATTERN.matcher(email).matches();
    }

    
    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
