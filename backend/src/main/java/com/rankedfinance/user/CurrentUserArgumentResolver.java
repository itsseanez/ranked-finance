package com.rankedfinance.user;

import org.springframework.core.MethodParameter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Builds the {@link CurrentUser} controller parameter from what CurrentHouseholdFilter read for
 * this request. Spring MVC asks each registered resolver whether it can fill a parameter, much like
 * Express middleware that sets {@code req.user}. Anyone else (a setup session, or a request the
 * filter didn't see) is refused.
 */
class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(CurrentUser.class);
    }

    @Override
    public CurrentUser resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) {
        if (webRequest.getAttribute(
                        CurrentHouseholdFilter.CURRENT_USER_ATTRIBUTE,
                        RequestAttributes.SCOPE_REQUEST)
                instanceof CurrentUser current) {
            return current;
        }
        throw new AccessDeniedException("not signed in as a person");
    }
}
