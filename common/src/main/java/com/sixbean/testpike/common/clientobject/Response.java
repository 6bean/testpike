package com.sixbean.testpike.common.clientobject;


import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

public class Response<T> {

    private String code;
    private String msg;
    private T data;

    /**
     * Stable error key of the localized error contract; omitted from the
     * payload when null so every existing consumer sees the identical shape.
     */
    @JsonProperty("message_key")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String messageKey;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Object[] params;

    public Response() {
    }

    public Response(String code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    public static <T> Response<T> builderSuccess() {
        return new Response<>("0", null, null);
    }

    public static <T> Response<T> builderSuccess(T data) {
        return new Response<>("0", null, data);
    }

    public static <T> Response<T> builderFail(String code, String msg) {
        return new Response<>(code, msg, null);
    }

    /**
     * Fail envelope carrying the localized error contract (stable key plus
     * positional interpolation arguments). The formatted {@code msg} stays
     * populated as the readable fallback for clients without the key table.
     */
    public static <T> Response<T> builderFail(String code, String msg, String messageKey, Object[] params) {
        Response<T> resp = new Response<>(code, msg, null);
        resp.messageKey = messageKey;
        resp.params = params;
        return resp;
    }

    
    public boolean isSuccess() {
        return "0".equals(code);
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public void setMessageKey(String messageKey) {
        this.messageKey = messageKey;
    }

    public Object[] getParams() {
        return params;
    }

    public void setParams(Object[] params) {
        this.params = params;
    }
}
