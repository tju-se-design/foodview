package com.foodview.common.api;

import java.util.List;

/**
 * 统一分页响应载荷，字段约定与 API-Contract 及 CONVENTION 一致。
 */
public record PageResult<T>(List<T> records, long total, long page, long size) {
}
