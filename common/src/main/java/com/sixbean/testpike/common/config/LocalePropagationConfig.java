package com.sixbean.testpike.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;

/**
 * Publishes the X-Locale resolver under DispatcherServlet's well-known bean
 * name ("localeResolver"), replacing the stock Accept-Language resolver on
 * every web module that imports it. One config class, imported by each
 * application — the propagation rule stays in a single source.
 */
@Configuration(proxyBeanMethods = false)
public class LocalePropagationConfig {

    @Bean(name = DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
    public LocaleResolver xLocaleHeaderResolver() {
        return new XLocaleResolver();
    }
}
