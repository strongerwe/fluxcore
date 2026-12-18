package io.fluxcore.user.api.admin;

import io.fluxcore.common.ApiError;

/**
 * 描述人员操作可对外公开的业务错误。
 *
 * <p>类型：class；源文件：StaffProblem.java</p>
 * <p>创建时间：2026-12-18 14:33:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class StaffProblem extends RuntimeException {
    final int status;
    final String code;

    StaffProblem(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    StaffProblem(int status, ApiError error) {
        this(status, error.name(), error.message());
    }

    static StaffProblem invalid() {
        return new StaffProblem(400, ApiError.INVALID_ARGUMENT);
    }
}
