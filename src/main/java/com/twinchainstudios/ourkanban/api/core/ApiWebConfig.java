package com.twinchainstudios.ourkanban.api.core;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Enforces {@link RequireScope} on every /v1 handler. */
@Configuration
public class ApiWebConfig implements WebMvcConfigurer {

    private final com.twinchainstudios.ourkanban.api.service.LegacyAudit legacyAudit;

    public ApiWebConfig(com.twinchainstudios.ourkanban.api.service.LegacyAudit legacyAudit) {
        this.legacyAudit = legacyAudit;
    }

    @Override
    public void addInterceptors(@NonNull InterceptorRegistry registry) {
        registry.addInterceptor(new ScopeInterceptor()).addPathPatterns("/v1/**", "/v1");
        // Web-app REST actions go to the activity log too.
        registry.addInterceptor(legacyAudit).excludePathPatterns("/v1/**", "/v1");
    }

    static class ScopeInterceptor implements HandlerInterceptor {
        @Override
        public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull Object handler) {
            if (!(handler instanceof HandlerMethod hm)) return true;
            RequireScope scope = hm.getMethodAnnotation(RequireScope.class);
            if (scope == null) scope = hm.getBeanType().getAnnotation(RequireScope.class);
            if (scope == null) {
                throw new IllegalStateException("Missing @RequireScope on " + hm.getShortLogMessage());
            }
            if (scope.value().equals("public")) return true;
            ApiContext.require().requireScope(scope.value());
            return true;
        }
    }
}
