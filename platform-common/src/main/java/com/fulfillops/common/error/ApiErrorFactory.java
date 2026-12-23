package com.fulfillops.common.error;

import com.fulfillops.common.web.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatusCode;

public final class ApiErrorFactory {

    private ApiErrorFactory() {
    }

    public static ApiError create(HttpStatusCode status, String code, String message, HttpServletRequest request) {
        return create(status, code, message, request, null);
    }

    public static ApiError create(HttpStatusCode status, String code, String message, HttpServletRequest request,
                                  Map<String, String> fieldErrors) {
        return new ApiError(Instant.now(), status.value(), code, message, request.getRequestURI(),
                CorrelationId.current(), fieldErrors);
    }
}
