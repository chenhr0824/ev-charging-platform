package com.evcharging.monitoring.dto;

/** 只带一句说明的动作用请求体：acknowledge / accept / arrive / verify / close。 */
public record CommentRequest(String comment) {
}