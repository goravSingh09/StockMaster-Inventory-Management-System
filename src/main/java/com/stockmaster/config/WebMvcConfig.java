package com.stockmaster.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.support.RequestDataValueProcessor;

import java.util.Collections;
import java.util.Map;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private static final String FORM_METHOD_ATTR = "STOCKMASTER_FORM_HTTP_METHOD";

    private final CsrfInterceptor csrfInterceptor;
    private final AuthInterceptor authInterceptor;

    public WebMvcConfig(CsrfInterceptor csrfInterceptor, AuthInterceptor authInterceptor) {
        this.csrfInterceptor = csrfInterceptor;
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(csrfInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/css/**", "/js/**", "/images/**", "/error")
                .order(1);

        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/login", "/logout", "/css/**", "/js/**", "/images/**", "/error")
                .order(2);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/css/**").addResourceLocations("classpath:/static/css/");
        registry.addResourceHandler("/js/**").addResourceLocations("classpath:/static/js/");
        registry.addResourceHandler("/images/**").addResourceLocations("classpath:/static/images/");
    }

    /**
     * Automatically embeds the hidden CSRF token field on all state-changing Thymeleaf forms.
     */
    @Bean("requestDataValueProcessor")
    public RequestDataValueProcessor requestDataValueProcessor() {
        return new RequestDataValueProcessor() {
            @Override
            public String processAction(HttpServletRequest request, String action, String httpMethod) {
                if (request != null) {
                    request.setAttribute(FORM_METHOD_ATTR, httpMethod);
                }
                return action;
            }

            @Override
            public String processFormFieldValue(HttpServletRequest request, String name, String value, String type) {
                return value;
            }

            @Override
            public Map<String, String> getExtraHiddenFields(HttpServletRequest request) {
                if (request == null) {
                    return Collections.emptyMap();
                }
                Object methodObj = request.getAttribute(FORM_METHOD_ATTR);
                String method = (methodObj instanceof String m) ? m.toUpperCase() : "POST";
                if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
                    return Collections.emptyMap();
                }
                Object csrfAttr = request.getAttribute(CsrfTokenService.REQUEST_ATTR_CSRF);
                if (csrfAttr instanceof CsrfTokenService.CsrfTokenView view && view.getToken() != null) {
                    return Collections.singletonMap(view.getParameterName(), view.getToken());
                }
                return Collections.emptyMap();
            }

            @Override
            public String processUrl(HttpServletRequest request, String url) {
                return url;
            }
        };
    }
}
