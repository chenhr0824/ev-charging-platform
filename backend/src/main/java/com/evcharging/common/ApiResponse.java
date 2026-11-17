package com.evcharging.common;

public record ApiResponse<T>(String code, String message, T data) {
}
