package gsrs.controller;

import gsrs.controller.hateoas.DefaultGsrsEntityToControllerMapper;
import gsrs.controller.hateoas.GsrsUnwrappedEntityModelProcessor;
import ix.core.controllers.EntityFactory;
import ix.core.interfaces.GsrsJsonMapper;
import ix.core.interfaces.GsrsJsonMapperResolver;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.autoconfigure.WebMvcRegistrations;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Configuration that generates the GSRS Standard Rest API routes
 * by parsing the GSRS custom annotations {@link AbstractGsrsEntityController}
 * and all the custom GSRS route mapping annotations such as {@link GetGsrsRestApiMapping} etc.
 */
@Configuration
public class GsrsWebConfig {

    public abstract static class GsrsJsonMapperInterceptor implements MethodInterceptor {

        @Override
        public Object invoke(MethodInvocation invocation) {
            return ReflectionUtils.invokeMethod(invocation.getMethod(), getObject(), invocation.getArguments());
        }

        protected abstract GsrsJsonMapper getObject();

    }

    @Bean
    public GsrsJsonMapper gsrsJsonMapper(GsrsJsonMapperResolver gsrsMapperResolver) {
        ProxyFactory factory = new ProxyFactory();
        factory.setInterfaces(GsrsJsonMapper.class);
        factory.setTargetClass(EntityFactory.EntityMapper.class);
        factory.addAdvice(new GsrsJsonMapperInterceptor() {

            @Override
            protected GsrsJsonMapper getObject() {
                return gsrsMapperResolver.getMapper();
            }

        });

        return (GsrsJsonMapper) factory.getProxy();
    }

    @Bean("legacyJsonMapper")
    public JsonMapper standardJsonMapper() {
        return JsonMapper.builderWithJackson2Defaults()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    @Bean
    public GsrsUnwrappedEntityModelProcessor gsrsUnwrappedEntityModelProcessor(){
        return new GsrsUnwrappedEntityModelProcessor();
    }

    @Bean("defaultMapper")
    public tools.jackson.databind.json.JsonMapper jacksonJsonMapper() {
        return EntityFactory.EntityMapper.COMPACT_ENTITY_MAPPER().getJsonMapper();
    }

    @Bean
    public GsrsJsonMapperResolver gsrsMapperResolver() {
        return new RequestMatchingEntityMapperResolver();
    }

    /**
     *
     * This is the code that creates all the api/v1/* mapping based on the custom GSRSApiController annotations.
     */

    @Bean
    public WebMvcRegistrations webMvcRegistrationsHandlerMapping(DefaultGsrsEntityToControllerMapper entityToControllerMapper) {
        return new GsrsWebMvcRegistrations(entityToControllerMapper);

    }

    @Bean
    public DefaultGsrsEntityToControllerMapper gsrsEntityToControllerMapper(){
        return new DefaultGsrsEntityToControllerMapper();
    }

    @Bean
    public JacksonJsonHttpMessageConverter mappingJacksonHttpMessageConverter( @Qualifier("defaultMapper") JsonMapper jacksonJsonMapper) {
        return new JacksonJsonHttpMessageConverter(jacksonJsonMapper);
    }

    /*
    This was done for springDoc, but could potentially affect other code behavior.

    If we want to limit it to spring-doc codex said to do this:
    Yes. Best way is to replace the global “put `ByteArrayHttpMessageConverter` first for everything” with a small converter that only
    claims `byte[]` responses for springdoc URLs.
     ```
     converterList.add(0, new SpringdocByteArrayHttpMessageConverter());
     ```
    and that converter would only return `true` when:
    - response body type is `byte[]`
    - current request path is `/v3/api-docs` or under `/v3/api-docs/**`
    For all other GSRS endpoints, it would say “not mine,” and Spring would continue using the normal converter order.
     */
//    @Bean
//    public WebMvcConfigurer gsrsByteArrayMessageConverterConfigurer() {
//        return new WebMvcConfigurer() {
//            @Override
//            public void configureMessageConverters(HttpMessageConverters.ServerBuilder converters) {
//                converters.configureMessageConvertersList(converterList -> {
//                    converterList.removeIf(ByteArrayHttpMessageConverter.class::isInstance);
//                    converterList.add(0, new ByteArrayHttpMessageConverter());
//                });
//            }
//        };
//    }


   // __aw__ finalize this choice
    @Bean
    public WebMvcConfigurer gsrsByteArrayMessageConverterConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void configureMessageConverters(
                    HttpMessageConverters.ServerBuilder converters) {

                converters.configureMessageConvertersList(converterList -> {
                    converterList.removeIf(
                            ByteArrayHttpMessageConverter.class::isInstance);

                    converterList.add(0, new ByteArrayHttpMessageConverter() {
                        @Override
                        public boolean canWrite(
                                Class<?> clazz,
                                org.springframework.http.MediaType mediaType) {

                            if (!super.canWrite(clazz, mediaType)) {
                                return false;
                            }

                            org.springframework.web.context.request.RequestAttributes attributes =
                                    org.springframework.web.context.request.RequestContextHolder
                                            .getRequestAttributes();

                            if (!(attributes instanceof org.springframework.web.context.request.ServletRequestAttributes requestAttributes)) {
                                return false;
                            }

                            jakarta.servlet.http.HttpServletRequest request =
                                    requestAttributes.getRequest();

                            String requestUri = request.getRequestURI();
                            String contextPath = request.getContextPath();

                            String path = requestUri.substring(contextPath.length());

                            return path.equals("/v3/api-docs")
                                    || path.startsWith("/v3/api-docs/");
                        }
                    });
                });
            }
        };
    }

}
