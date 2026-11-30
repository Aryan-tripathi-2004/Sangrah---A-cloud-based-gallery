package com.example.Media.config;

import com.example.Media.config.converter.WildcardAwareResourceRegionHttpMessageConverter;
import com.example.Media.config.resolver.CurrentUserIdArgumentResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.ResourceRegionHttpMessageConverter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web MVC configuration to register custom argument resolvers, wildcard-aware
 * {@link ResourceRegion} streaming converter support, and Spring Data page DTO serialization.
 */
@Configuration
@EnableSpringDataWebSupport(pageSerializationMode = PageSerializationMode.VIA_DTO)
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final CurrentUserIdArgumentResolver currentUserIdArgumentResolver;

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentUserIdArgumentResolver);
    }

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        WildcardAwareResourceRegionHttpMessageConverter converter = new WildcardAwareResourceRegionHttpMessageConverter();
        for (int i = 0; i < converters.size(); i++) {
            if (converters.get(i) instanceof ResourceRegionHttpMessageConverter) {
                converters.set(i, converter);
                return;
            }
        }
        converters.add(0, converter);
    }
}
