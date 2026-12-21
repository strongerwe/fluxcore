package io.fluxcore.inventory;

/**
 * 区分库存请求校验、查无数据与业务冲突。
 *
 * <p>类型：class；源文件：StockProblem.java</p>
 * <p>创建时间：2026-12-19 10:28:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
final class StockProblem extends RuntimeException {
    final int status;

    StockProblem(int status, String code) {
        super(code);
        this.status = status;
    }

    static void require(boolean valid) {
        if (!valid) {
            throw new StockProblem(400, "INVALID_ARGUMENT");
        }
    }

    static StockProblem conflict() { return new StockProblem(409, "STOCK_CONFLICT"); }
}
