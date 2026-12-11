package com.sixbean.testpike.common.client;

import com.sixbean.testpike.common.exception.BizErrorCode;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.web.client.RestClient;

import java.net.URI;

/**
 * <ul>
 * </ul>
 *
 */
public final class RestClientInvoker {

    
    public static final String OPERATOR_HEADER = "X-Operator-Id";

    /**
     * Single source for the locale hop header. The UI stamps it at the entry
     * (shared axios road), DispatcherServlet exposes it through the
     * XLocaleResolver, and every RestClientInvoker call forwards it so
     * downstream modules render refusals in the same language.
     */
    public static final String LOCALE_HEADER = "X-Locale";

    private RestClientInvoker() {
    }

    /**
     * Attaches the current request locale only when a request-bound locale
     * context exists — scheduler/async threads without one must not invent a
     * locale for the downstream side.
     */
    private static RestClient.RequestBodySpec withLocale(RestClient.RequestBodySpec spec) {
        if (LocaleContextHolder.getLocaleContext() != null) {
            spec = spec.header(LOCALE_HEADER, LocaleContextHolder.getLocale().toLanguageTag());
        }
        return spec;
    }

    
    public static <T> T call(RestClient rest, HttpMethod method, String uri, Object body,
                             ParameterizedTypeReference<Response<T>> type, Long operatorId) {
        RestClient.RequestBodySpec spec = rest.method(method).uri(URI.create(uri));
        spec = withLocale(spec);
        if (operatorId != null) {
            spec = spec.header(OPERATOR_HEADER, String.valueOf(operatorId));
        }
        if (body != null) {
            spec = spec.body(body);
        }
        try {
            return handleResponse(spec.retrieve().body(type));
        } catch (java.util.concurrent.CancellationException cancelled) {
            // The JDK client reports its read window expiry as a cancelled
            // future when the body read happens to lose the race; surface it
            // through the same transport-failure face as any other timeout.
            throw new org.springframework.web.client.ResourceAccessException(
                    "请求在读取窗口内未完成，已取消",
                new java.io.InterruptedIOException("read window elapsed"));
        }
    }

    
    public static <T> T callMultipart(RestClient rest, String uri, MultipartBodyBuilder body,
                                      ParameterizedTypeReference<Response<T>> type, Long operatorId) {
        RestClient.RequestBodySpec spec = rest.method(HttpMethod.POST).uri(URI.create(uri));
        spec = withLocale(spec);
        if (operatorId != null) {
            spec = spec.header(OPERATOR_HEADER, String.valueOf(operatorId));
        }
        if (body != null) {
            spec = spec.body(body.build());
        }
        try {
            return handleResponse(spec.retrieve().body(type));
        } catch (java.util.concurrent.CancellationException cancelled) {
            throw new org.springframework.web.client.ResourceAccessException(
                    "请求在读取窗口内未完成，已取消",
                new java.io.InterruptedIOException("read window elapsed"));
        }
    }

    
    private static <T> T handleResponse(Response<T> resp) {
        if (resp == null || !"0".equals(resp.getCode())) {
            String message = resp == null ? "core 服务返回空响应"
                    : (resp.getMsg() == null ? "core 服务处理失败" : String.valueOf(resp.getMsg()));
            int code = resp == null ? BizErrorCode.INTERNAL_ERROR : parseCode(resp.getCode());
            ServiceException ex = new ServiceException(message, code);
            // Re-attach the localized error contract produced upstream so the
            // bridging service can re-emit message_key/params unchanged.
            if (resp != null && resp.getMessageKey() != null) {
                ex.withMessageKey(resp.getMessageKey(), resp.getParams());
            }
            throw ex;
        }
        return resp.getData();
    }

    
    private static final java.time.Duration INTERNAL_READ_TIMEOUT = java.time.Duration.ofSeconds(30);

    /**
     * Read window applied to the default internal legs. Callers that must name the
     * applied budget in a rejection message read it here instead of restating the
     * number, so the sentence and the transport budget cannot drift apart.
     */
    public static java.time.Duration internalReadWindow() {
        return INTERNAL_READ_TIMEOUT;
    }

    
    private static final int INTERNAL_CONNECT_TIMEOUT_MS = 3000;

    
    public static RestClient defaultRestClient(String baseUrl) {
        return defaultRestClient(baseUrl, INTERNAL_READ_TIMEOUT);
    }

    
    public static RestClient defaultRestClient(String baseUrl, java.time.Duration readTimeout) {
        org.springframework.http.client.JdkClientHttpRequestFactory factory =
                new org.springframework.http.client.JdkClientHttpRequestFactory(
                        java.net.http.HttpClient.newBuilder()
                                .connectTimeout(java.time.Duration.ofMillis(INTERNAL_CONNECT_TIMEOUT_MS))
                                .build());
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultStatusHandler(org.springframework.http.HttpStatusCode::isError,
                        (request, response) -> {
                        })
                .build();
    }

    private static int parseCode(String code) {
        try {
            return Integer.parseInt(code);
        } catch (NumberFormatException e) {
            return BizErrorCode.INTERNAL_ERROR;
        }
    }
}
