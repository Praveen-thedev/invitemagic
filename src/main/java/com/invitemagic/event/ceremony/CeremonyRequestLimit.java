package com.invitemagic.event.ceremony;

import com.invitemagic.validation.BoundedRequestBody;
import java.io.IOException;
import java.lang.reflect.Type;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

@ControllerAdvice(assignableTypes = CeremonyController.class)
class CeremonyRequestLimit extends RequestBodyAdviceAdapter {
    private static final int LIMIT = 64 * 1024;

    @Override
    public boolean supports(MethodParameter parameter, Type target, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input, MethodParameter parameter,
            Type target, Class<? extends HttpMessageConverter<?>> converter) throws IOException {
        return BoundedRequestBody.read(input,LIMIT,"Ceremony request is too large");
    }
}
