package com.retailhigh.config;

import com.retailhigh.common.PatchField;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import io.swagger.v3.oas.models.media.Schema;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JavaType;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Iterator;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "Retailhigh Backend API",
                version = "v1",
                description = """
                        Production-oriented retail catalogue, multi-store inventory, and JWT authentication REST API for Retailhigh.
                        
                        Authentication uses HS256 JWT access tokens (15-minute TTL) in the Authorization Bearer header, paired with
                        rotating opaque refresh tokens (`refresh_...`). Staff and Store Manager endpoints enforce single-store isolation.
                        """
        ),
        servers = {
                @Server(url = "/", description = "Current Server")
        },
        security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
)
@SecurityScheme(
        name = OpenApiConfig.BEARER_AUTH_SCHEME,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "HS256 JWT access token issued by POST /api/v1/auth/login or POST /api/v1/auth/refresh"
)
public class OpenApiConfig {

    public static final String BEARER_AUTH_SCHEME = "bearerAuth";

    @Bean
    public ModelConverter patchFieldModelConverter() {
        return new ModelConverter() {
            @Override
            public Schema<?> resolve(
                    AnnotatedType type,
                    ModelConverterContext context,
                    Iterator<ModelConverter> chain
            ) {
                Type unwrappedInner = unwrapPatchFieldType(type.getType());
                if (unwrappedInner != null) {
                    AnnotatedType unwrappedType = new AnnotatedType()
                            .type(unwrappedInner)
                            .ctxAnnotations(type.getCtxAnnotations())
                            .parent(type.getParent())
                            .resolveAsRef(type.isResolveAsRef())
                            .jsonViewAnnotation(type.getJsonViewAnnotation())
                            .skipSchemaName(type.isSkipSchemaName())
                            .skipJsonIdentity(type.isSkipJsonIdentity())
                            .skipOverride(type.isSkipOverride())
                            .propertyName(type.getPropertyName())
                            .schemaProperty(type.isSchemaProperty())
                            .jsonUnwrappedHandler(type.getJsonUnwrappedHandler());
                    Schema<?> resolved = context.resolve(unwrappedType);
                    if (resolved != null) {
                        if (resolved.getTypes() == null && resolved.getType() != null) {
                            resolved.addType(resolved.getType());
                            resolved.setType(null);
                        }
                        if (resolved.getTypes() != null && !resolved.getTypes().contains("null")) {
                            resolved.addType("null");
                        }
                    }
                    return resolved;
                }
                if (chain.hasNext()) {
                    return chain.next().resolve(type, context, chain);
                }
                return null;
            }
        };
    }

    private static Type unwrapPatchFieldType(Type rawType) {
        if (rawType instanceof JavaType javaType) {
            if (PatchField.class.isAssignableFrom(javaType.getRawClass())) {
                return javaType.containedTypeCount() > 0 ? javaType.containedType(0) : Object.class;
            }
        } else if (rawType instanceof ParameterizedType paramType) {
            if (paramType.getRawType() instanceof Class<?> clazz && PatchField.class.isAssignableFrom(clazz)) {
                Type[] args = paramType.getActualTypeArguments();
                return args.length > 0 ? args[0] : Object.class;
            }
        } else if (rawType instanceof Class<?> clazz && PatchField.class.isAssignableFrom(clazz)) {
            return Object.class;
        }
        return null;
    }
}
